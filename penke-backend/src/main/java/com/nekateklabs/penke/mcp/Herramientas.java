package com.nekateklabs.penke.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.deteccion.DetectorFirmas;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Analisis;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Caja;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Candidato;
import com.nekateklabs.penke.deteccion.VistaPrevia;
import com.nekateklabs.penke.mcp.Confirmador.Abierto;
import com.nekateklabs.penke.mcp.Confirmador.Aprobacion;
import com.nekateklabs.penke.mcp.Confirmador.OpcionCert;
import com.nekateklabs.penke.mcp.Confirmador.Solicitud;
import com.nekateklabs.penke.mcp.McpServer.Progreso;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.FirmaService;
import com.nekateklabs.penke.service.FirmaService.Credencial;
import com.nekateklabs.penke.service.FirmaService.Firma;
import com.nekateklabs.penke.service.FirmaService.FirmaException;
import com.nekateklabs.penke.service.FirmaService.Sello;
import com.nekateklabs.penke.service.PdfSignatureVerifier;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Las herramientas del MCP de Penké: analizar_pdf, vista_previa, firmar,
 * verificar y certificados. Los errores esperables vuelven como resultado con
 * isError y un código estable, para que la IA se lo explique a la persona.
 */
public final class Herramientas {

    /** Valida el certificado antes de firmar (en pruebas se reemplaza). */
    public interface Validador {
        CertValidator.Resultado validar(Credencial c) throws Exception;
    }

    /** Tokens del almacén de Windows disponibles para firmar. */
    public interface Tokens {
        List<Map<String, String>> listar();
    }

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SIN_PANTALLA = "SIN_PANTALLA";

    private final FirmaService firmas;
    private final Confirmador confirmador;
    private final Validador validador;
    private final CertificadosRecordados recordados;
    private final Tokens tokens;

    /** Último análisis de cada PDF: los números de lugar que vio la IA. */
    private final Map<String, AnalisisGuardado> analisis = Collections.synchronizedMap(
        new LinkedHashMap<>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, AnalisisGuardado> e) { return size() > 20; }
        });
    private final ReentrantLock unaFirmaALaVez = new ReentrantLock();

    private record AnalisisGuardado(long modificado, long tamano, Analisis analisis) {}

    public Herramientas(FirmaService firmas, Confirmador confirmador, Validador validador,
                        CertificadosRecordados recordados, Tokens tokens) {
        this.firmas = firmas;
        this.confirmador = confirmador;
        this.validador = validador;
        this.recordados = recordados;
        this.tokens = tokens;
    }

    // ---------------------------------------------------------------- catálogo

    boolean existe(String nombre) {
        return List.of("analizar_pdf", "vista_previa", "firmar", "verificar", "certificados").contains(nombre);
    }

    ArrayNode lista() {
        ArrayNode l = F.arrayNode();

        ObjectNode analizar = herramienta(l, "analizar_pdf", "Buscar dónde firmar",
            "Analiza un PDF y devuelve los lugares donde puede ir la firma, numerados: campos de firma, líneas "
            + "de firma, rótulos como «Firma:», «Elaborado por» o «Atentamente», y recuadros. Para cada lugar da "
            + "la página, el rectángulo del sello en puntos PDF (origen abajo a la izquierda), la escala a la que "
            + "cabe (1 = 170×56 pt; mínimo 0.4), la calidad (BIEN, QR_PEQUENO, QR_MUY_PEQUENO o NO_CABE), la "
            + "alineación y el motivo. «recomendado» es el lugar más probable. No modifica el archivo.", true);
        ObjectNode pa = propiedades(analizar);
        ruta(pa);
        numero(pa, "escala_maxima", "Tope de la escala del sello (por defecto 1; entre 0.4 y 2).");
        requeridos(analizar, "ruta");

        ObjectNode vista = herramienta(l, "vista_previa", "Ver dónde quedaría la firma",
            "Devuelve una imagen PNG de una página con los lugares de firma numerados y el sello de Penké pintado "
            + "al tamaño con el que quedaría. Azul con ★ = recomendado, verde = cabe bien, ámbar = sello reducido, "
            + "rojo punteado = no cabe. Muéstrasela a la persona para que elija. Las posiciones manuales "
            + "aparecen con letras (A, B…). No modifica el archivo.", true);
        ObjectNode pv = propiedades(vista);
        ruta(pv);
        entero(pv, "pagina", "Página a mostrar (desde 1). Por defecto, la del lugar recomendado.");
        ObjectNode ids = pv.putObject("candidatos");
        ids.put("type", "array");
        ids.put("description", "Números de lugar a marcar (de analizar_pdf). Por defecto, todos los de la página.");
        ids.putObject("items").put("type", "integer");
        manuales(pv, "posiciones", "Posiciones elegidas a mano para ver cómo quedarían.");
        entero(pv, "dpi", "Resolución de la imagen (50–200, por defecto 100).");
        requeridos(vista, "ruta");

        ObjectNode firmar = herramienta(l, "firmar", "Firmar el PDF",
            "Firma el PDF en los lugares elegidos, una firma con sello por lugar. Antes de firmar, Penké abre una "
            + "ventana en la computadora de la persona con el resumen, el certificado y la contraseña: la persona "
            + "confirma ahí. No pidas la contraseña en el chat. Guarda el resultado en «Penké Firmas» junto al "
            + "original (o en carpeta_salida) sin tocar el original, y devuelve la ruta del PDF firmado.", false);
        ObjectNode pf = propiedades(firmar);
        ruta(pf);
        ObjectNode ub = pf.putObject("ubicaciones");
        ub.put("type", "array");
        ub.put("minItems", 1);
        ub.put("description", "Dónde firmar: {\"candidato\": n} con un número de analizar_pdf, o "
            + "{\"pagina\", \"left\", \"bottom\", \"escala\"} en puntos PDF para una posición a mano.");
        ObjectNode item = ub.putObject("items");
        item.put("type", "object");
        ObjectNode ip = item.putObject("properties");
        entero(ip, "candidato", "Número de lugar de analizar_pdf.");
        entero(ip, "pagina", "Página (desde 1), para una posición a mano.");
        numero(ip, "left", "Borde izquierdo del sello en puntos PDF.");
        numero(ip, "bottom", "Borde inferior del sello en puntos PDF.");
        numero(ip, "escala", "Escala del sello (1 = 170×56 pt; 0.4 a 2).");
        texto(pf, "certificado", "Opcional: ruta de un .p12/.pfx, o «token» / «token:<alias>» para un token USB. "
            + "Si no se indica, la persona lo elige en la ventana.");
        texto(pf, "carpeta_salida", "Opcional: carpeta donde crear «Penké Firmas». Por defecto, la del original.");
        texto(pf, "razon", "Opcional: razón de la firma (p. ej. «Aprobado»).");
        texto(pf, "localizacion", "Opcional: lugar de la firma (p. ej. «Loja»).");
        ObjectNode qr = pf.putObject("qr_verificable");
        qr.put("type", "boolean");
        qr.put("description", "Opcional: el QR enlaza a una página pública de verificación en penke.nekateklabs.com "
            + "(publica nombre y cédula del firmante). Por defecto no; la persona puede cambiarlo en la ventana.");
        requeridos(firmar, "ruta", "ubicaciones");

        ObjectNode verificar = herramienta(l, "verificar", "Verificar firmas",
            "Revisa las firmas de un PDF: titular, entidad, fecha, si cada firma es válida y si el documento "
            + "cambió después de firmarse.", true);
        ObjectNode pver = propiedades(verificar);
        ruta(pver);
        requeridos(verificar, "ruta");

        herramienta(l, "certificados", "Certificados disponibles",
            "Lista los certificados con los que se puede firmar: archivos .p12/.pfx ya usados con Penké y tokens "
            + "USB del almacén de Windows. No pide contraseñas.", true);
        return l;
    }

    private static ObjectNode herramienta(ArrayNode l, String nombre, String titulo, String descripcion, boolean soloLectura) {
        ObjectNode h = l.addObject();
        h.put("name", nombre);
        h.put("title", titulo);
        h.put("description", descripcion);
        ObjectNode schema = h.putObject("inputSchema");
        schema.put("type", "object");
        schema.putObject("properties");
        ObjectNode notas = h.putObject("annotations");
        notas.put("title", titulo);
        notas.put("readOnlyHint", soloLectura);
        notas.put("destructiveHint", false);
        notas.put("idempotentHint", soloLectura);
        notas.put("openWorldHint", !soloLectura);
        return h;
    }

    private static ObjectNode propiedades(ObjectNode h) { return (ObjectNode) h.path("inputSchema").path("properties"); }

    private static void requeridos(ObjectNode h, String... campos) {
        ArrayNode r = ((ObjectNode) h.path("inputSchema")).putArray("required");
        for (String c : campos) r.add(c);
    }

    private static void ruta(ObjectNode p) { texto(p, "ruta", "Ruta completa del archivo PDF en esta computadora."); }

    private static void texto(ObjectNode p, String n, String d) { p.putObject(n).put("type", "string").put("description", d); }

    private static void numero(ObjectNode p, String n, String d) { p.putObject(n).put("type", "number").put("description", d); }

    private static void entero(ObjectNode p, String n, String d) { p.putObject(n).put("type", "integer").put("description", d); }

    private static void manuales(ObjectNode p, String n, String d) {
        ObjectNode a = p.putObject(n);
        a.put("type", "array");
        a.put("description", d + " Cada una: {\"pagina\", \"left\", \"bottom\", \"escala\"} en puntos PDF.");
        ObjectNode ip = a.putObject("items").put("type", "object").putObject("properties");
        entero(ip, "pagina", "Página (desde 1).");
        numero(ip, "left", "Borde izquierdo en puntos PDF.");
        numero(ip, "bottom", "Borde inferior en puntos PDF.");
        numero(ip, "escala", "Escala del sello (0.4 a 2).");
    }

    // ---------------------------------------------------------------- llamadas

    ObjectNode llamar(String nombre, ObjectNode args, Progreso progreso) {
        try {
            return switch (nombre) {
                case "analizar_pdf" -> analizar(args);
                case "vista_previa" -> vistaPrevia(args);
                case "firmar" -> firmar(args, progreso);
                case "verificar" -> verificar(args);
                case "certificados" -> certificados();
                default -> fallo("HERRAMIENTA_DESCONOCIDA", "Herramienta desconocida: " + nombre, Map.of());
            };
        } catch (FirmaException e) {
            return fallo(e.code(), e.getMessage(), e.extra());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fallo("CANCELADO", "La operación se canceló.", Map.of());
        } catch (Exception e) {
            String m = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return fallo("ERROR_INTERNO", m, Map.of());
        }
    }

    private ObjectNode analizar(ObjectNode args) throws Exception {
        Path pdf = pdf(args);
        double tope = args.hasNonNull("escala_maxima") ? args.get("escala_maxima").asDouble(1.0) : 1.0;
        Analisis a = analizarYGuardar(pdf, tope);

        ObjectNode r = MAPPER.valueToTree(a);
        r.put("ruta", pdf.toString());
        r.put("escalaMinima", StampGeometry.MIN_SCALE);
        r.put("siguientePaso", a.candidatos().isEmpty()
            ? "No se encontró un lugar claro. Usa vista_previa para mostrar la página y pide a la persona una posición."
            : "Usa vista_previa en la página " + paginaDe(a, a.recomendado()) + " y pregunta a la persona dónde firmar.");
        return exito(r);
    }

    private ObjectNode vistaPrevia(ObjectNode args) throws Exception {
        Path pdf = pdf(args);
        Analisis a = analisisVigente(pdf).orElseGet(() -> {
            try { return analizarYGuardar(pdf, 1.0); } catch (Exception e) { throw new RuntimeException(e); }
        });
        int pagina = args.hasNonNull("pagina") ? args.get("pagina").asInt() : paginaDe(a, a.recomendado());

        List<Integer> elegidos = new ArrayList<>();
        args.path("candidatos").forEach(n -> elegidos.add(n.asInt()));
        List<VistaPrevia.Marca> marcas = new ArrayList<>();
        for (Candidato c : a.candidatos()) {
            if (c.pagina() != pagina || (!elegidos.isEmpty() && !elegidos.contains(c.id()))) continue;
            marcas.add(VistaPrevia.Marca.de(c, a.recomendado()));
        }
        int letra = 0;
        List<Sello> manuales = sellosManuales(args.path("posiciones"));
        for (Sello s : manuales) {
            String etiqueta = String.valueOf((char) ('A' + letra++));
            if (s.pagina() != pagina) continue;
            Caja caja = new Caja(s.left(), s.bottom(), Math.round(s.width()), Math.round(s.height()));
            marcas.add(new VistaPrevia.Marca(etiqueta, pagina, caja, DetectorFirmas.calidad(s.scale()), caja, false));
        }

        int dpi = args.hasNonNull("dpi") ? args.get("dpi").asInt() : VistaPrevia.DPI_DEFECTO;
        VistaPrevia.Imagen img = VistaPrevia.generar(pdf, pagina, marcas, perfilDeMuestra(), dpi);

        StringBuilder leyenda = new StringBuilder("Página " + pagina + " de " + a.paginas() + ". ");
        if (marcas.isEmpty()) leyenda.append("No hay lugares marcados en esta página.");
        for (VistaPrevia.Marca m : marcas) {
            leyenda.append("\n").append(m.etiqueta()).append(m.destacada() ? " ★" : "").append(": ").append(m.calidad());
            a.candidatos().stream().filter(c -> String.valueOf(c.id()).equals(m.etiqueta())).findFirst()
                .ifPresent(c -> leyenda.append(" — ").append(c.motivo())
                    .append(" (sello al ").append(Math.round(c.escala() * 100)).append(" %)"));
        }
        List<Integer> otras = a.candidatos().stream().map(Candidato::pagina).filter(p -> p != pagina).distinct().sorted().toList();
        if (!otras.isEmpty()) leyenda.append("\nTambién hay lugares en las páginas ").append(otras).append(".");

        ObjectNode r = F.objectNode();
        ArrayNode contenido = r.putArray("content");
        ObjectNode imagen = contenido.addObject();
        imagen.put("type", "image");
        imagen.put("data", Base64.getEncoder().encodeToString(img.png()));
        imagen.put("mimeType", "image/png");
        contenido.addObject().put("type", "text").put("text", leyenda.toString());
        r.put("isError", false);
        return r;
    }

    private ObjectNode verificar(ObjectNode args) throws Exception {
        Path pdf = pdf(args);
        PdfSignatureVerifier.Resultado res = PdfSignatureVerifier.verificar(pdf);
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        ObjectNode r = F.objectNode();
        r.put("ruta", pdf.toString());
        r.put("documentoValido", res.documentoValido());
        ArrayNode l = r.putArray("firmas");
        for (PdfSignatureVerifier.Firma f : res.firmas()) {
            ObjectNode o = l.addObject();
            o.put("firmante", f.titular().nombre());
            o.put("cedula", f.titular().cedula());
            o.put("entidad", f.entidad());
            o.put("fecha", f.fecha() != null ? sdf.format(f.fecha()) : null);
            o.put("valida", f.valida());
            o.put("integra", f.integra());
            o.put("certificado", f.certificado() != null ? f.certificado().estado().name() : null);
            o.put("razon", f.razon());
            o.put("aviso", f.aviso());
        }
        if (res.firmas().isEmpty()) r.put("nota", "El documento no tiene firmas electrónicas.");
        return exito(r);
    }

    private ObjectNode certificados() {
        ObjectNode r = F.objectNode();
        r.set("archivos", MAPPER.valueToTree(recordados.lista()));
        r.set("tokens", MAPPER.valueToTree(tokens.listar()));
        r.put("nota", "Para usar otro archivo, pasa su ruta en «certificado» al firmar o elígelo en la ventana de Penké. "
            + "La contraseña la escribe la persona en esa ventana.");
        return exito(r);
    }

    // ---------------------------------------------------------------- firmar

    private ObjectNode firmar(ObjectNode args, Progreso progreso) throws Exception {
        Path pdf = pdf(args);
        JsonNode ubicaciones = args.path("ubicaciones");
        if (!ubicaciones.isArray() || ubicaciones.isEmpty()) {
            throw new FirmaException("FALTAN_UBICACIONES", "Indica al menos un lugar en «ubicaciones».");
        }

        List<Sello> sellos = new ArrayList<>();
        List<Confirmador.Lugar> lugares = new ArrayList<>();
        List<String> etiquetas = new ArrayList<>();
        Analisis a = null;
        for (JsonNode u : ubicaciones) {
            if (u.hasNonNull("candidato")) {
                if (a == null) a = analisisVigente(pdf).orElse(null);
                if (a == null) {
                    throw new FirmaException("ANALISIS_VENCIDO",
                        "El PDF no se ha analizado o cambió desde el análisis. Vuelve a usar analizar_pdf.");
                }
                int id = u.get("candidato").asInt();
                Candidato c = a.candidatos().stream().filter(x -> x.id() == id).findFirst()
                    .orElseThrow(() -> new FirmaException("CANDIDATO_DESCONOCIDO", "No existe el lugar " + id + "."));
                if ("NO_CABE".equals(c.calidad())) {
                    throw new FirmaException("NO_CABE", "En el lugar " + id + " el sello no cabe sin tapar texto. "
                        + "Elige otro lugar o indica una posición a mano.");
                }
                sellos.add(new Sello(c.pagina(), c.sello().left(), c.sello().bottom(), c.escala()));
                lugares.add(new Confirmador.Lugar("Página " + c.pagina() + " · lugar " + id,
                    c.motivo() + tamano(c.escala())));
                etiquetas.add(String.valueOf(id));
            } else {
                Sello s = sellosManuales(F.arrayNode().add(u)).get(0);
                sellos.add(s);
                lugares.add(new Confirmador.Lugar("Página " + s.pagina() + " · posición indicada",
                    "En x " + s.left() + ", y " + s.bottom() + " pt" + tamano(s.scale())));
                etiquetas.add(String.valueOf(sellos.size()));
            }
        }
        FirmaService.validarDocumento(pdf, true, sellos);
        FirmaService.validarSellos(pdf, true, sellos);

        Path base = pdf.getParent();
        if (args.hasNonNull("carpeta_salida") && !args.get("carpeta_salida").asText().isBlank()) {
            base = Path.of(args.get("carpeta_salida").asText()).toAbsolutePath().normalize();
        }

        List<OpcionCert> opciones = opcionesDeCertificado();
        OpcionCert sugerida = certificadoPedido(args.path("certificado").asText(null), opciones);
        if (sugerida != null && !opciones.contains(sugerida)) {
            opciones = new ArrayList<>(opciones);
            opciones.add(0, sugerida);
        }
        if (sugerida == null && !opciones.isEmpty()) sugerida = opciones.get(0);

        Solicitud solicitud = new Solicitud(pdf.getFileName().toString(), pdf.getParent().toString(), lugares,
            args.path("razon").asText(""), args.path("localizacion").asText(""),
            args.path("qr_verificable").asBoolean(false), opciones, sugerida, miniatura(pdf, sellos, etiquetas));

        Optional<Aprobacion> aprobacion;
        unaFirmaALaVez.lockInterruptibly();
        Thread aviso = avisador(progreso);
        try {
            aprobacion = confirmador.confirmar(solicitud, this::abrir);
        } catch (IllegalStateException e) {
            throw new FirmaException(SIN_PANTALLA, e.getMessage());
        } finally {
            aviso.interrupt();
            unaFirmaALaVez.unlock();
        }
        if (aprobacion.isEmpty()) {
            throw new FirmaException("CANCELADO", "La persona canceló la firma en la ventana de Penké. "
                + "No reintentes a menos que te lo pida.");
        }

        Aprobacion ok = aprobacion.get();
        Credencial cred = ok.abierto().credencial();
        try {
            Firma firma = firmas.firmar(cred, pdf, true, sellos, solicitud.razon(), solicitud.localizacion(), ok.qrVerificable());
            Path salida = FirmaService.guardar(firma.pdf(), pdf, base);

            CertProfile perfil = CertProfile.from(cred.cert());
            if (ok.cert().tipo() == OpcionCert.Tipo.ARCHIVO) {
                recordados.recordar(ok.cert().ruta(), perfil.nombre(), perfil.cedula(),
                    new SimpleDateFormat("dd/MM/yyyy").format(cred.cert().getNotAfter()));
            }

            ObjectNode r = F.objectNode();
            r.put("rutaFirmado", salida.toString());
            r.put("firmante", perfil.nombre());
            r.put("cedula", perfil.cedula());
            r.put("firmas", sellos.size());
            ArrayNode usados = r.putArray("sellos");
            for (Sello s : sellos) {
                usados.addObject().put("pagina", s.pagina()).put("left", s.left()).put("bottom", s.bottom())
                    .put("escala", s.scale());
            }
            if (ok.abierto().validacion() != null
                    && ok.abierto().validacion().estado() == CertValidator.Estado.REVOCACION_DESCONOCIDA) {
                r.put("avisoCertificado", ok.abierto().validacion().detalle());
            }
            if (firma.verificacionId() != null) {
                r.putObject("verificacion").put("url", firma.verificacionUrl())
                    .put("estado", firma.verificacionEstado().name().toLowerCase());
            }
            return exito(r);
        } finally {
            if (cred.password() != null) Arrays.fill(cred.password(), '\0');
        }
    }

    private static String tamano(double escala) {
        long pct = Math.round(escala * 100);
        return pct == 100 ? "" : " · sello al " + pct + " %";
    }

    /** De cerca, el primer sello pedido con los demás de su página; sin imagen si algo falla. */
    private Confirmador.Miniatura miniatura(Path pdf, List<Sello> sellos, List<String> etiquetas) {
        try {
            Sello primero = sellos.get(0);
            List<VistaPrevia.Marca> marcas = new ArrayList<>();
            for (int i = 0; i < sellos.size(); i++) {
                Sello s = sellos.get(i);
                Caja caja = new Caja(s.left(), s.bottom(), Math.round(s.width()), Math.round(s.height()));
                marcas.add(new VistaPrevia.Marca(etiquetas.get(i), s.pagina(), caja, DetectorFirmas.calidad(s.scale()), caja, false));
            }
            Caja foco = new Caja(primero.left(), primero.bottom(), Math.round(primero.width()), Math.round(primero.height()));
            VistaPrevia.Imagen img = VistaPrevia.recorte(pdf, primero.pagina(), marcas, perfilDeMuestra(), 110, foco, 70);
            long otras = sellos.stream().map(Sello::pagina).filter(p -> p != primero.pagina()).distinct().count();
            String pie = "Página " + primero.pagina() + (otras > 0 ? " · y " + otras + (otras == 1 ? " página más" : " páginas más") : "");
            return new Confirmador.Miniatura(img.png(), pie);
        } catch (Exception e) {
            return null;
        }
    }

    /** Abre el certificado elegido en la ventana y lo valida; los errores se muestran en ella. */
    private Abierto abrir(OpcionCert cert, char[] clave) throws Exception {
        Credencial c = cert.tipo() == OpcionCert.Tipo.TOKEN
            ? FirmaService.token(cert.alias(), clave)
            : FirmaService.archivo(Path.of(cert.ruta()), clave != null ? clave : new char[0]);
        return new Abierto(c, validador.validar(c));
    }

    private static Thread avisador(Progreso progreso) {
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    progreso.avisar("Esperando que la persona confirme en la ventana de Penké…");
                    Thread.sleep(10_000);
                }
            } catch (InterruptedException ignored) {
                // terminó la espera
            }
        }, "penke-mcp-progreso");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private List<OpcionCert> opcionesDeCertificado() {
        List<OpcionCert> o = new ArrayList<>();
        for (CertificadosRecordados.Recordado r : recordados.lista()) {
            String nombre = r.nombre() != null && !r.nombre().isBlank() ? r.nombre() : Path.of(r.ruta()).getFileName().toString();
            o.add(OpcionCert.archivo(r.ruta(), nombre + " — " + Path.of(r.ruta()).getFileName()));
        }
        for (Map<String, String> t : tokens.listar()) {
            o.add(OpcionCert.token(t.get("alias"), t.getOrDefault("nombre", t.get("alias")) + " — token USB"));
        }
        return o;
    }

    private static OpcionCert certificadoPedido(String pedido, List<OpcionCert> opciones) throws FirmaException {
        if (pedido == null || pedido.isBlank()) return null;
        String p = pedido.trim();
        if (p.equalsIgnoreCase("token") || p.toLowerCase().startsWith("token:")) {
            String alias = p.length() > 6 ? p.substring(6).trim() : null;
            return opciones.stream()
                .filter(o -> o.tipo() == OpcionCert.Tipo.TOKEN && (alias == null || alias.equals(o.alias())))
                .findFirst()
                .orElseThrow(() -> new FirmaException("TOKEN_NO_ENCONTRADO",
                    "No se encontró un token USB" + (alias != null ? " con el alias " + alias : "")
                    + ". Conéctalo o usa certificados para ver los disponibles."));
        }
        Path ruta = Path.of(p).toAbsolutePath().normalize();
        String n = ruta.getFileName().toString().toLowerCase();
        if (!n.endsWith(".p12") && !n.endsWith(".pfx")) {
            throw new FirmaException("CERTIFICADO_INVALIDO", "El certificado debe ser un archivo .p12 o .pfx.");
        }
        if (!Files.isRegularFile(ruta)) {
            throw new FirmaException("CERTIFICADO_NO_ENCONTRADO", "No existe el archivo " + ruta);
        }
        return opciones.stream()
            .filter(o -> o.tipo() == OpcionCert.Tipo.ARCHIVO && ruta.toString().equalsIgnoreCase(o.ruta()))
            .findFirst()
            .orElse(OpcionCert.archivo(ruta.toString(), ruta.getFileName().toString()));
    }

    // ---------------------------------------------------------------- apoyo

    private Analisis analizarYGuardar(Path pdf, double tope) throws Exception {
        long mod = Files.getLastModifiedTime(pdf).toMillis(), tam = Files.size(pdf);
        Analisis a = DetectorFirmas.analizar(pdf, tope);
        analisis.put(clave(pdf), new AnalisisGuardado(mod, tam, a));
        return a;
    }

    /** El último análisis, si el archivo no cambió desde entonces. */
    private Optional<Analisis> analisisVigente(Path pdf) throws Exception {
        AnalisisGuardado g = analisis.get(clave(pdf));
        if (g == null) return Optional.empty();
        if (g.modificado() != Files.getLastModifiedTime(pdf).toMillis() || g.tamano() != Files.size(pdf)) {
            return Optional.empty();
        }
        return Optional.of(g.analisis());
    }

    private static String clave(Path pdf) { return pdf.toString().toLowerCase(); }

    private static int paginaDe(Analisis a, Integer id) {
        if (id != null) {
            for (Candidato c : a.candidatos()) if (c.id() == id) return c.pagina();
        }
        return a.candidatos().isEmpty() ? 1 : a.candidatos().get(0).pagina();
    }

    private CertProfile perfilDeMuestra() {
        List<CertificadosRecordados.Recordado> r = recordados.lista();
        if (r.isEmpty() || r.get(0).nombre() == null || r.get(0).nombre().isBlank()) return null;
        return new CertProfile(CertProfile.Tipo.PERSONA_NATURAL, r.get(0).nombre(), "", "", "", "");
    }

    private static List<Sello> sellosManuales(JsonNode lista) throws FirmaException {
        List<Sello> out = new ArrayList<>();
        if (!lista.isArray()) return out;
        for (JsonNode u : lista) {
            if (!u.hasNonNull("pagina") || !u.hasNonNull("left") || !u.hasNonNull("bottom")) {
                throw new FirmaException("UBICACION_INVALIDA",
                    "Cada posición necesita pagina, left y bottom (y opcionalmente escala), o un candidato.");
            }
            double escala = u.hasNonNull("escala") ? u.get("escala").asDouble() : 1.0;
            if (escala < StampGeometry.MIN_SCALE - 1e-9 || escala > StampGeometry.MAX_SCALE + 1e-9) {
                throw new FirmaException("ESCALA_INVALIDA", "La escala debe estar entre "
                    + StampGeometry.MIN_SCALE + " y " + StampGeometry.MAX_SCALE + ".");
            }
            out.add(new Sello(u.get("pagina").asInt(), (int) Math.round(u.get("left").asDouble()),
                (int) Math.round(u.get("bottom").asDouble()), escala));
        }
        return out;
    }

    /** Ruta de un PDF existente, absoluta y normalizada. */
    private static Path pdf(ObjectNode args) throws Exception {
        String r = args.path("ruta").asText("").trim();
        if (r.isEmpty()) throw new FirmaException("FALTA_RUTA", "Indica la ruta del PDF en «ruta».");
        Path p = Path.of(r).toAbsolutePath().normalize();
        if (!Files.isRegularFile(p)) {
            throw new FirmaException("DOCUMENT_NOT_FOUND", "No existe el archivo " + p, 400, Map.of("ruta", p.toString()));
        }
        byte[] cabecera = new byte[5];
        try (InputStream in = Files.newInputStream(p)) {
            if (in.readNBytes(cabecera, 0, 5) < 5 || !new String(cabecera).startsWith("%PDF")) {
                throw new FirmaException("NO_ES_PDF", "El archivo no es un PDF: " + p);
            }
        }
        return p;
    }

    private static ObjectNode exito(ObjectNode datos) {
        ObjectNode r = F.objectNode();
        r.putArray("content").addObject().put("type", "text").put("text", datos.toPrettyString());
        r.set("structuredContent", datos);
        r.put("isError", false);
        return r;
    }

    private static ObjectNode fallo(String codigo, String mensaje, Map<String, Object> extra) {
        ObjectNode datos = F.objectNode();
        datos.put("code", codigo);
        datos.put("error", mensaje);
        extra.forEach((k, v) -> datos.set(k, MAPPER.valueToTree(v)));
        ObjectNode r = F.objectNode();
        r.putArray("content").addObject().put("type", "text").put("text", datos.toPrettyString());
        r.put("isError", true);
        return r;
    }

    // ---------------------------------------------------------------- tokens de Windows

    /**
     * El almacén de Windows guarda también certificados que no son de firma
     * (de apps, de desarrollo): se ofrecen solo los que permiten firmar y
     * vienen de una entidad acreditada en Ecuador (sin consultar revocación aquí).
     */
    static boolean sirveParaFirmar(X509Certificate cert, Certificate[] cadena) {
        boolean[] ku = cert.getKeyUsage();
        if (ku == null || !(ku[0] || (ku.length > 1 && ku[1]))) return false;
        CertValidator.Resultado r = CertValidator.validar(cert, cadena != null ? Arrays.asList(cadena) : null, new Date(), false);
        return r.estado() != CertValidator.Estado.NO_CONFIABLE;
    }

    /** Tokens vigentes del almacén de Windows (en otros sistemas, ninguno). */
    public static List<Map<String, String>> tokensDeWindows() {
        List<Map<String, String>> out = new ArrayList<>();
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return out;
        try {
            KeyStore ks = KeyStore.getInstance("Windows-MY");
            ks.load(null, null);
            SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy");
            for (String alias : Collections.list(ks.aliases())) {
                try {
                    if (!ks.isKeyEntry(alias)) continue;
                    X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
                    if (cert == null || new Date().after(cert.getNotAfter())) continue;
                    if (!sirveParaFirmar(cert, ks.getCertificateChain(alias))) continue;
                    CertProfile perfil = CertProfile.from(cert);
                    Map<String, String> info = new HashMap<>();
                    info.put("alias", alias);
                    info.put("nombre", perfil.nombre());
                    info.put("cedula", perfil.cedula());
                    info.put("validoHasta", sdf.format(cert.getNotAfter()));
                    out.add(info);
                } catch (Exception ignored) {
                    // un certificado ilegible no impide listar los demás
                }
            }
        } catch (Exception ignored) {
            // sin almacén disponible
        }
        return out;
    }
}
