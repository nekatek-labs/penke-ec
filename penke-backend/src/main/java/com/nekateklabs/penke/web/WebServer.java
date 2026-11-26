package com.nekateklabs.penke.web;

import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.CertValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.service.FirmaDiferida;
import com.nekateklabs.penke.service.PdfSignatureVerifier;
import com.nekateklabs.penke.service.PenkeSigner;
import com.nekateklabs.penke.service.PenkeStampPainter;
import io.javalin.Javalin;
import io.javalin.config.SizeUnit;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Motor de Penké Web (Cloud Run). Solo firma en dos pasos: la clave privada se
 * queda en el navegador y aquí solo llegan el PDF y el certificado público.
 *
 * <pre>
 * POST /v1/preparar  (multipart) pdf, cadena, pagina, left, bottom, escala, razon?, lugar?
 *      → application/pdf (revisión preparada) + cabecera Penke-Atributos (lo que se firma)
 * POST /v1/completar (multipart) pdf (preparado), cadena, firma
 *      → application/pdf (firmado)
 * </pre>
 *
 * Sin estado y sin disco: nada del documento se guarda ni se registra. Las rutas
 * del backend de escritorio ({@code BackendServer}, que leen archivos locales)
 * no existen aquí.
 */
public final class WebServer {

    private static final Logger LOG = Logger.getLogger(WebServer.class.getName());

    static final int MAX_PDF_MB = 20;
    static final int MAX_CADENA = 10;
    static final ZoneId ECUADOR = ZoneId.of("America/Guayaquil");
    static final DateTimeFormatter FECHA_SELLO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'xxx");
    static final String CABECERAS_EXPUESTAS = "Penke-Atributos, Penke-Algoritmo, Penke-Firmante, Penke-Aviso, Penke-Perfil, Penke-Fecha, Penke-Serie";
    /** Id del QR verificable: el mismo formato que VerificationRegistry.nuevoId(). */
    static final Pattern QR_ID = Pattern.compile("^[A-Za-z0-9_-]{22}$");
    static final String URL_VERIFICACION = env("PENKE_VERIFICACION_URL", "https://penke.nekateklabs.com").replaceAll("/+$", "");

    /** Un problema que se le muestra tal cual a la persona. */
    static final class ErrorWeb extends RuntimeException {
        final int status;
        final String code;

        ErrorWeb(int status, String code, String mensaje) {
            super(mensaje);
            this.status = status;
            this.code = code;
        }
    }

    static final ObjectMapper JSON = new ObjectMapper();

    private final Set<String> origenes;
    private final Limitador limitador;
    private final List<X509Certificate> anclasExtra;

    WebServer(Set<String> origenes, Limitador limitador, List<X509Certificate> anclasExtra) {
        this.origenes = origenes;
        this.limitador = limitador;
        this.anclasExtra = anclasExtra;
    }

    public static void main(String[] args) throws Exception {
        int puerto = Integer.parseInt(env("PORT", "8080"));
        Set<String> origenes = Arrays.stream(env("PENKE_WEB_ORIGENES",
                "https://penke.nekateklabs.com,http://localhost:4321").split(","))
            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
        // Solo para pruebas locales: una CA de prueba adicional. Nunca en producción.
        List<X509Certificate> extra = new ArrayList<>();
        String caPrueba = System.getenv("PENKE_WEB_CA_PRUEBA");
        if (caPrueba != null && !caPrueba.isBlank()) {
            try (InputStream in = Files.newInputStream(Path.of(caPrueba))) {
                for (var c : CertificateFactory.getInstance("X.509").generateCertificates(in)) extra.add((X509Certificate) c);
            }
            LOG.warning("PENKE_WEB_CA_PRUEBA activa: se aceptan certificados de una CA de prueba");
        }
        new WebServer(origenes, new Limitador(200, 10 * 60_000L), extra).crear().start("0.0.0.0", puerto);
        LOG.info("Penké Web (motor) en el puerto " + puerto + "; orígenes " + origenes);
    }

    private static String env(String nombre, String porDefecto) {
        String v = System.getenv(nombre);
        return v == null || v.isBlank() ? porDefecto : v;
    }

    Javalin crear() {
        Javalin app = Javalin.create(config -> {
            config.showJavalinBanner = false;
            config.http.maxRequestSize = (long) (MAX_PDF_MB + 5) * 1024 * 1024;
            config.jetty.multipartConfig.maxFileSize(MAX_PDF_MB, SizeUnit.MB);
            config.jetty.multipartConfig.maxInMemoryFileSize(MAX_PDF_MB, SizeUnit.MB);
            config.jetty.multipartConfig.maxTotalRequestSize(MAX_PDF_MB + 5, SizeUnit.MB);
        });

        app.before(ctx -> {
            String origin = ctx.header("Origin");
            if (origin != null && origenes.contains(origin)) {
                ctx.header("Access-Control-Allow-Origin", origin);
                ctx.header("Access-Control-Expose-Headers", CABECERAS_EXPUESTAS);
            }
            ctx.header("Vary", "Origin");
            ctx.header("Cache-Control", "no-store");
            ctx.header("X-Content-Type-Options", "nosniff");
        });
        app.options("/*", ctx -> {
            String origin = ctx.header("Origin");
            if (origin != null && origenes.contains(origin)) {
                ctx.header("Access-Control-Allow-Methods", "POST, GET, OPTIONS");
                ctx.header("Access-Control-Allow-Headers", "Content-Type");
                ctx.header("Access-Control-Max-Age", "600");
            }
            ctx.status(204);
        });

        app.exception(ErrorWeb.class, (e, ctx) -> ctx.status(e.status).json(Map.of("code", e.code, "error", e.getMessage())));
        app.exception(Exception.class, (e, ctx) -> {
            // Nunca se registra el contenido del documento ni del certificado
            LOG.warning(ctx.path() + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
            ctx.status(500).json(Map.of("code", "INTERNAL_ERROR",
                "error", "No se pudo procesar el documento. Intenta de nuevo."));
        });

        app.get("/salud", ctx -> ctx.result("ok"));
        app.post("/v1/preparar", this::preparar);
        app.post("/v1/completar", this::completar);
        app.post("/v1/verificar", this::verificar);
        return app;
    }

    // ── Paso 1 ───────────────────────────────────────────────────────────────

    void preparar(Context ctx) throws Exception {
        if (!limitador.permitir(ip(ctx))) {
            throw new ErrorWeb(429, "TOO_MANY_REQUESTS", "Demasiadas firmas seguidas. Espera unos minutos.");
        }
        byte[] pdf = archivo(ctx, "pdf");
        List<X509Certificate> cadena = cadena(ctx.formParam("cadena"));
        X509Certificate cert = cadena.get(0);
        int pagina = entero(ctx.formParam("pagina"), "pagina");
        float left = decimal(ctx.formParam("left"), "left");
        float bottom = decimal(ctx.formParam("bottom"), "bottom");
        double escala = StampGeometry.clampScale(decimalOr(ctx.formParam("escala"), 1.0));
        String razon = texto(ctx.formParam("razon"), 120);
        String lugar = texto(ctx.formParam("lugar"), 120);
        // QR verificable: el navegador elige el id y, al terminar, publica el registro firmado en /v/<id>
        String qrId = ctx.formParam("qrId");
        if (qrId != null && !qrId.isBlank() && !QR_ID.matcher(qrId).matches()) {
            throw new ErrorWeb(400, "INVALID_FIELD", "El identificador del QR no es válido.");
        }

        CertValidator.Resultado v = CertValidator.validar(cert, cadena, new Date(), true, anclasExtra);
        if (!v.valido() && v.estado() != CertValidator.Estado.REVOCACION_DESCONOCIDA) {
            throw new ErrorWeb(422, "CERT_" + v.estado().name(), v.detalle());
        }

        float ancho = StampGeometry.width(escala), alto = StampGeometry.height(escala);
        try (PDDocument doc = abrir(pdf)) {
            if (pagina < 1 || pagina > doc.getNumberOfPages()) {
                throw new ErrorWeb(400, "INVALID_PAGE", "Esa página no existe en el documento.");
            }
            PDRectangle box = doc.getPage(pagina - 1).getCropBox();
            boolean fuera = left < box.getLowerLeftX() || left + ancho > box.getUpperRightX()
                || bottom < box.getLowerLeftY() || bottom + alto > box.getUpperRightY();
            if (fuera) throw new ErrorWeb(400, "STAMP_OUT_OF_BOUNDS", "El sello queda fuera de la página. Muévelo hacia adentro.");
        }

        CertProfile perfil = CertProfile.from(cert);
        ZonedDateTime ahora = ZonedDateTime.now(ECUADOR).truncatedTo(ChronoUnit.SECONDS);
        String fechaIso = ahora.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String qr = qrId != null && !qrId.isBlank() ? URL_VERIFICACION + "/v/" + qrId : PenkeStampPainter.qrTexto(perfil, fechaIso);
        PenkeStampPainter sello = new PenkeStampPainter(perfil, ahora.format(FECHA_SELLO), qr);
        PenkeSigner.Request request = new PenkeSigner.Request(perfil.nombre(), razon, lugar,
            GregorianCalendar.from(ahora), pagina, left, bottom, ancho, alto, sello);

        PenkeSigner.Prepared prep = PenkeSigner.prepare(pdf, request);
        byte[] atributos = FirmaDiferida.atributosFirmados(prep.contenido(), cadena);

        ctx.header("Penke-Atributos", Base64.getEncoder().encodeToString(atributos));
        ctx.header("Penke-Algoritmo", FirmaDiferida.algoritmo(cert));
        // Para el registro del QR verificable (mismos campos que VerificationRegistry.registro)
        ctx.header("Penke-Perfil", cabecera(JSON.writeValueAsString(Map.of(
            "tipo", perfil.tipo().name(), "nombre", perfil.nombre(), "cargo", perfil.cargo(),
            "razonSocial", perfil.razonSocial(), "ruc", perfil.ruc(),
            "cedula", perfil.esEmpresa() ? "" : perfil.cedulaEnmascarada()))));
        ctx.header("Penke-Fecha", fechaIso);
        ctx.header("Penke-Serie", cert.getSerialNumber().toString(16));
        ctx.header("Penke-Firmante", cabecera(perfil.nombre()));
        if (v.estado() == CertValidator.Estado.REVOCACION_DESCONOCIDA) {
            ctx.header("Penke-Aviso", cabecera(v.detalle()));
        }
        ctx.contentType("application/pdf").result(prep.pdf());
    }

    // ── Paso 2 ───────────────────────────────────────────────────────────────

    // ── Verificar ────────────────────────────────────────────────────────────

    /** Firmas de un PDF: integridad, certificado (cadena de Ecuador y revocación) y cambios posteriores. */
    void verificar(Context ctx) throws Exception {
        if (!limitador.permitir(ip(ctx))) {
            throw new ErrorWeb(429, "TOO_MANY_REQUESTS", "Demasiadas consultas seguidas. Espera unos minutos.");
        }
        byte[] pdf = archivo(ctx, "pdf");
        try (PDDocument doc = abrir(pdf)) { /* solo valida que se pueda leer */ }
        PdfSignatureVerifier.Resultado r = PdfSignatureVerifier.verificar(pdf);
        List<Map<String, Object>> firmas = new ArrayList<>();
        for (PdfSignatureVerifier.Firma f : r.firmas()) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("nombre", f.titular().nombre());
            m.put("tipo", f.titular().tipo().name());
            m.put("cargo", f.titular().cargo());
            m.put("razonSocial", f.titular().razonSocial());
            m.put("ruc", f.titular().ruc());
            m.put("cedula", f.titular().esEmpresa() ? "" : f.titular().cedulaEnmascarada());
            m.put("entidad", f.entidad());
            m.put("fecha", f.fecha() != null ? f.fecha().toInstant().toString() : null);
            m.put("razon", f.razon());
            m.put("integra", f.integra());
            m.put("certificado", f.certificado().estado().name());
            m.put("valida", f.valida());
            m.put("aviso", f.aviso());
            firmas.add(m);
        }
        ctx.json(Map.of("firmas", firmas, "documentoValido", r.documentoValido()));
    }

    void completar(Context ctx) throws Exception {
        if (!limitador.permitir(ip(ctx))) {
            throw new ErrorWeb(429, "TOO_MANY_REQUESTS", "Demasiadas firmas seguidas. Espera unos minutos.");
        }
        byte[] preparado = archivo(ctx, "pdf");
        List<X509Certificate> cadena = cadena(ctx.formParam("cadena"));
        byte[] firma = base64(ctx.formParam("firma"), "firma");
        X509Certificate cert = cadena.get(0);

        // El certificado debe ser el mismo cuyo nombre quedó en el sello y en la firma pendiente
        try (PDDocument doc = abrir(preparado)) {
            PDSignature pendiente = doc.getLastSignatureDictionary();
            String nombre = CertProfile.from(cert).nombre();
            if (pendiente == null || !nombre.equals(pendiente.getName())) {
                throw new ErrorWeb(422, "CERT_MISMATCH", "El certificado no es el mismo con el que se preparó la firma.");
            }
        }
        CertValidator.Resultado v = CertValidator.validar(cert, cadena, new Date(), false, anclasExtra);
        if (!v.valido()) throw new ErrorWeb(422, "CERT_" + v.estado().name(), v.detalle());

        byte[] firmado;
        try {
            firmado = FirmaDiferida.completar(preparado, cadena, firma);
        } catch (FirmaDiferida.FirmaInvalida e) {
            throw new ErrorWeb(422, "SIGNATURE_INVALID", e.getMessage());
        } catch (IOException e) {
            throw new ErrorWeb(400, "PREPARED_INVALID", "Ese no es un documento preparado por Penké o ya está firmado.");
        }
        ctx.contentType("application/pdf").result(firmado);
    }

    // ── Entrada ──────────────────────────────────────────────────────────────

    static PDDocument abrir(byte[] pdf) {
        PDDocument doc;
        try {
            doc = Loader.loadPDF(pdf);
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("password")) {
                throw new ErrorWeb(422, "PDF_ENCRYPTED", "El PDF está protegido con contraseña. Quítale la protección primero.");
            }
            throw new ErrorWeb(422, "PDF_INVALID", "No se pudo leer el PDF: parece dañado.");
        }
        if (doc.isEncrypted()) {
            try { doc.close(); } catch (IOException ignored) {}
            throw new ErrorWeb(422, "PDF_ENCRYPTED", "El PDF está protegido. Quítale la protección y vuelve a intentarlo.");
        }
        return doc;
    }

    static byte[] archivo(Context ctx, String campo) throws IOException {
        UploadedFile f = ctx.uploadedFile(campo);
        if (f == null) throw new ErrorWeb(400, "MISSING_FIELD", "Falta el PDF.");
        if (f.size() > (long) MAX_PDF_MB * 1024 * 1024) {
            throw new ErrorWeb(413, "PDF_TOO_LARGE", "El PDF pesa más de " + MAX_PDF_MB + " MB.");
        }
        try (InputStream in = f.content()) {
            byte[] datos = in.readAllBytes();
            if (datos.length < 8 || !new String(datos, 0, Math.min(datos.length, 1024), StandardCharsets.ISO_8859_1).contains("%PDF-")) {
                throw new ErrorWeb(422, "PDF_INVALID", "Ese archivo no es un PDF.");
            }
            return datos;
        }
    }

    private static final Pattern BASE64_LISTA = Pattern.compile("\"([A-Za-z0-9+/=]+)\"");

    /** JSON con un arreglo de certificados DER en base64: el del firmante primero. */
    static List<X509Certificate> cadena(String json) {
        if (json == null || json.isBlank()) throw new ErrorWeb(400, "MISSING_FIELD", "Falta el certificado.");
        List<X509Certificate> certs = new ArrayList<>();
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Matcher m = BASE64_LISTA.matcher(json);
            while (m.find() && certs.size() <= MAX_CADENA) {
                byte[] der = Base64.getDecoder().decode(m.group(1));
                certs.add((X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der)));
            }
        } catch (Exception e) {
            throw new ErrorWeb(400, "CERT_INVALID", "El certificado no se pudo leer.");
        }
        if (certs.isEmpty() || certs.size() > MAX_CADENA) throw new ErrorWeb(400, "CERT_INVALID", "El certificado no se pudo leer.");
        return certs;
    }

    static byte[] base64(String valor, String campo) {
        if (valor == null || valor.isBlank()) throw new ErrorWeb(400, "MISSING_FIELD", "Falta " + campo + ".");
        try {
            return Base64.getDecoder().decode(valor.trim());
        } catch (IllegalArgumentException e) {
            throw new ErrorWeb(400, "INVALID_FIELD", "El campo " + campo + " no es válido.");
        }
    }

    static int entero(String v, String campo) {
        try { return Integer.parseInt(v.trim()); } catch (Exception e) {
            throw new ErrorWeb(400, "INVALID_FIELD", "El campo " + campo + " no es válido.");
        }
    }

    static float decimal(String v, String campo) {
        try {
            float f = Float.parseFloat(v.trim());
            if (!Float.isFinite(f)) throw new NumberFormatException();
            return f;
        } catch (Exception e) {
            throw new ErrorWeb(400, "INVALID_FIELD", "El campo " + campo + " no es válido.");
        }
    }

    static double decimalOr(String v, double porDefecto) {
        try { return v == null ? porDefecto : Double.parseDouble(v.trim()); } catch (Exception e) { return porDefecto; }
    }

    static String texto(String v, int max) {
        if (v == null) return "";
        String limpio = v.replaceAll("[\\p{Cntrl}]", " ").trim();
        return limpio.length() > max ? limpio.substring(0, max) : limpio;
    }

    /** Cloud Run pone la IP del cliente al inicio de X-Forwarded-For. */
    static String ip(Context ctx) {
        String fwd = ctx.header("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return ctx.ip();
    }

    /** Texto UTF-8 en una cabecera, legible con decodeURIComponent (espacios como %20, no «+»). */
    static String cabecera(String texto) {
        return URLEncoder.encode(texto, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
