package com.nekateklabs.penke.deteccion;

import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.deteccion.ExtractorPagina.Glifo;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;

import java.io.IOException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.DoubleFunction;
import java.util.regex.Pattern;

/**
 * Busca en un PDF los lugares donde suele ir una firma y calcula, para cada
 * uno, el sello de Penké más grande que cabe sin tapar nada.
 *
 * <p>Es determinista y no usa IA: campos de firma vacíos, líneas de firma
 * (trazos o "_____"), etiquetas como "Firma", "Elaborado por" o "C.I." y
 * recuadros vacíos. El sello se coloca con la misma geometría que usa el
 * firmador (esquina inferior izquierda, 170 × 56 pt por la escala).
 */
public final class DetectorFirmas {

    public enum Tipo { CAMPO_FIRMA, LINEA, ETIQUETA, RECUADRO }

    /** Rectángulo entero en puntos PDF (esquina inferior izquierda + tamaño). */
    public record Caja(int left, int bottom, int width, int height) {
        static Caja de(Rect r) {
            return new Caja(Math.round(r.x0()), Math.round(r.y0()), Math.round(r.w()), Math.round(r.h()));
        }
    }

    /**
     * Cómo se apoya el sello en su lugar. CENTRADO: en el medio del espacio
     * (línea con el nombre centrado debajo, celda o recuadro, bloque centrado).
     * INICIO: alineado al comienzo de la firma (línea o bloque alineados a la
     * izquierda, como una carta, o una raya "Firma: ____").
     */
    public enum Alineacion { CENTRADO, INICIO }

    /**
     * Un lugar posible para firmar. {@code sello} es donde quedaría el sello a
     * {@code escala}; {@code espacioLibre}, el hueco libre alrededor.
     * {@code calidad}: BIEN (escala ≥ 0.75), QR_PEQUENO (0.5–0.75: el QR impreso
     * puede costar leerse), QR_MUY_PEQUENO (0.4–0.5: se lee impreso con buena
     * calidad o acercando el PDF) o NO_CABE (ni al mínimo entra sin tapar texto).
     */
    public record Candidato(int id, int pagina, Tipo tipo, String motivo, double confianza,
                            double escala, String calidad, Alineacion alineacion, Caja sello, Caja espacioLibre) {}

    public record Pagina(int numero, float ancho, float alto, int rotacion, boolean escaneada) {}

    public record Analisis(int paginas, int firmasExistentes, Integer recomendado,
                           List<Pagina> detallePaginas, List<Candidato> candidatos, List<String> avisos) {}

    static final double PASO_ESCALA = 0.05;
    static final float AIRE = 1.5f;        // separación mínima entre el sello y lo que lo rodea
    static final float AIRE_BORDE = 0.5f;  // frente a líneas finas (bordes de celda) basta con no pisarlas
    static final float BORDE_PAGINA = 6f;  // el sello no se pega al borde de la página
    static final int MAX_CANDIDATOS = 30;

    static final Pattern CLAVE = Pattern.compile(
        "^(firma|firmado|elaborado|revisado|aprobado|autorizado|recibido|recibi|entregado|"
        + "responsable|representante legal|(el |la )?(contratante|contratista|arrendador|arrendatario|"
        + "comprador|vendedor|deudor|garante|solicitante|beneficiario)|testigo|vo\\.? ?bo|visto bueno|"
        + "atentamente|c\\.? ?[ic]\\.?|cedula|ruc)(?![a-z0-9]).*");
    /** Datos de identidad y cargos: refuerzan una línea de firma, pero solos no marcan dónde firmar. */
    static final Pattern SOLO_REFUERZO = Pattern.compile(
        "^(c\\.? ?[ic]\\.?|cedula|ruc|representante legal|responsable)(?![a-z0-9]).*");
    /** Encabezados con el espacio para firmar debajo. */
    private static final Pattern DEBAJO = Pattern.compile(
        "^(elaborado|revisado|aprobado|autorizado|recibido|entregado|atentamente|vo\\.? ?bo|visto bueno).*");
    private static final Pattern FIRMA_CON_DOS_PUNTOS = Pattern.compile("^firma[^:]{0,25}:\\s*$");

    private DetectorFirmas() {}

    public static Analisis analizar(Path pdf) throws IOException {
        return analizar(pdf, 1.0);
    }

    /** @param escalaMaxima tope del sello (1 = tamaño normal); se limita al rango del firmador. */
    public static Analisis analizar(Path pdf, double escalaMaxima) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return analizar(doc, escalaMaxima);
        }
    }

    public static Analisis analizar(PDDocument doc, double escalaMaxima) throws IOException {
        double tope = StampGeometry.clampScale(escalaMaxima);
        List<Pagina> paginas = new ArrayList<>();
        List<Candidato> todos = new ArrayList<>();
        List<String> avisos = new ArrayList<>();

        // Campos de firma del formulario: los vacíos son candidatos, los firmados ocupan
        List<List<Rect>> firmados = new ArrayList<>();
        for (int i = 0; i < doc.getNumberOfPages(); i++) firmados.add(new ArrayList<>());
        int existentes = 0;
        PDAcroForm form = doc.getDocumentCatalog().getAcroForm();
        if (form != null) {
            for (PDField f : form.getFieldTree()) {
                if (!(f instanceof PDSignatureField sf)) continue;
                boolean firmado = sf.getValue() != null;
                if (firmado) existentes++;
                for (PDAnnotationWidget w : sf.getWidgets()) {
                    int idx = paginaDe(doc, w);
                    PDRectangle r = w.getRectangle();
                    if (idx < 0 || r == null || r.getWidth() < 1 || r.getHeight() < 1) continue;
                    Rect caja = Rect.of(r.getLowerLeftX(), r.getLowerLeftY(), r.getUpperRightX(), r.getUpperRightY());
                    if (firmado) firmados.get(idx).add(caja);
                    else todos.add(campoFirma(idx + 1, caja, sf.getPartialName(), tope));
                }
            }
        }
        if (existentes > 0) {
            avisos.add("El documento ya tiene " + existentes + (existentes == 1 ? " firma" : " firmas")
                + "; la nueva firma se agrega sin invalidarlas.");
        }

        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            PDPage page = doc.getPage(i);
            PDRectangle box = page.getCropBox();
            Rect pagina = Rect.of(box.getLowerLeftX(), box.getLowerLeftY(), box.getUpperRightX(), box.getUpperRightY());
            ExtractorPagina ex = new ExtractorPagina(page);
            ex.procesar();

            long tinta = ex.glifos.stream().filter(g -> !g.blanco()).count();
            boolean escaneada = tinta < 30 && ex.imagenes.stream().anyMatch(im -> im.area() >= pagina.area() * 0.7f);
            paginas.add(new Pagina(i + 1, pagina.w(), pagina.h(), page.getRotation(), escaneada));
            if (escaneada) {
                avisos.add("La página " + (i + 1) + " parece escaneada (sin texto): indica a mano dónde firmar.");
                continue;
            }
            todos.addAll(new AnalisisPagina(i + 1, pagina, ex, firmados.get(i), tope).candidatos());
        }

        List<Candidato> finales = numerar(sinRepetidos(todos));
        Integer recomendado = finales.stream()
            .filter(c -> !"NO_CABE".equals(c.calidad()))
            .max(Comparator.comparingDouble(Candidato::confianza)
                .thenComparingInt(Candidato::pagina))
            .map(Candidato::id).orElse(null);
        if (finales.isEmpty()) {
            avisos.add("No se encontró un lugar claro para firmar; indica la página y la posición.");
        }
        return new Analisis(doc.getNumberOfPages(), existentes, recomendado, paginas, finales, avisos);
    }

    // ---------------------------------------------------------------------------------------

    private static Candidato campoFirma(int pagina, Rect campo, String nombre, double tope) {
        double s = Math.min(tope, Math.min(campo.w() / StampGeometry.WIDTH_PT, campo.h() / StampGeometry.HEIGHT_PT));
        s = Math.floor(s / PASO_ESCALA + 1e-9) * PASO_ESCALA;
        boolean cabe = s >= StampGeometry.MIN_SCALE - 1e-9;
        double escala = cabe ? s : StampGeometry.MIN_SCALE;
        float w = StampGeometry.width(escala), h = StampGeometry.height(escala);
        Rect sello = Rect.conTamano(campo.cx() - w / 2, campo.cy() - h / 2, w, h);
        return new Candidato(0, pagina, Tipo.CAMPO_FIRMA,
            "Campo de firma" + (nombre != null && !nombre.isBlank() ? " «" + nombre + "»" : ""),
            cabe ? 0.98 : 0.6, redondear(escala), cabe ? calidad(escala) : "NO_CABE", Alineacion.CENTRADO,
            Caja.de(sello), Caja.de(campo));
    }

    public static String calidad(double escala) {
        if (escala >= 0.75 - 1e-9) return "BIEN";
        return escala >= 0.5 - 1e-9 ? "QR_PEQUENO" : "QR_MUY_PEQUENO";
    }

    private static double redondear(double s) {
        return Math.round(s * 100) / 100.0;
    }

    private static int paginaDe(PDDocument doc, PDAnnotationWidget w) throws IOException {
        if (w.getPage() != null) {
            int idx = doc.getPages().indexOf(w.getPage());
            if (idx >= 0) return idx;
        }
        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            for (PDAnnotation a : doc.getPage(i).getAnnotations()) {
                if (a.getCOSObject() == w.getCOSObject()) return i;
            }
        }
        return -1;
    }

    /** Si dos candidatos ponen el sello casi en el mismo sitio, queda el de más confianza. */
    private static List<Candidato> sinRepetidos(List<Candidato> todos) {
        List<Candidato> orden = new ArrayList<>(todos);
        orden.sort(Comparator.comparingDouble(Candidato::confianza).reversed());
        List<Candidato> out = new ArrayList<>();
        for (Candidato c : orden) {
            Rect rc = rect(c.sello());
            boolean repetido = out.stream().anyMatch(o -> o.pagina() == c.pagina()
                && rect(o.sello()).interseccion(rc) > 0.4f * Math.min(rc.area(), rect(o.sello()).area()));
            if (!repetido) out.add(c);
        }
        return out;
    }

    /** Numera en orden de lectura: página, de arriba abajo, de izquierda a derecha. */
    private static List<Candidato> numerar(List<Candidato> cs) {
        List<Candidato> orden = new ArrayList<>(cs);
        orden.sort(Comparator.comparingInt(Candidato::pagina)
            .thenComparing(c -> -(c.sello().bottom() + c.sello().height()) / 12)  // misma "fila" con tolerancia
            .thenComparingInt(c -> c.sello().left()));
        if (orden.size() > MAX_CANDIDATOS) {
            Set<Candidato> mejores = new HashSet<>(orden.stream()
                .sorted(Comparator.comparingDouble(Candidato::confianza).reversed())
                .limit(MAX_CANDIDATOS).toList());
            orden.removeIf(c -> !mejores.contains(c));
        }
        List<Candidato> out = new ArrayList<>();
        int id = 1;
        for (Candidato c : orden) {
            out.add(new Candidato(id++, c.pagina(), c.tipo(), c.motivo(), c.confianza(), c.escala(),
                c.calidad(), c.alineacion(), c.sello(), c.espacioLibre()));
        }
        return out;
    }

    private static Rect rect(Caja c) {
        return Rect.conTamano(c.left(), c.bottom(), c.width(), c.height());
    }

    private static boolean esRotuloDeFirma(Segmento s) {
        return CLAVE.matcher(s.norm()).matches() && !SOLO_REFUERZO.matcher(s.norm()).matches();
    }

    static String normalizar(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    // =======================================================================================

    /** Texto reconstruido: una frase de una línea, separada de las vecinas por un hueco grande. */
    record Segmento(String texto, String norm, Rect caja) {}

    /** Todo el análisis de una página. */
    private static final class AnalisisPagina {
        private final int numero;
        private final Rect pagina;
        private final Rect limite;
        private final double tope;
        private final ExtractorPagina ex;
        private final List<Segmento> segmentos = new ArrayList<>();
        private final List<Rect> lineasTexto = new ArrayList<>();   // "_____" escritas con texto
        private final List<Rect> obstaculos = new ArrayList<>();
        private final List<Rect> bordes = new ArrayList<>();        // líneas finas: margen menor
        private final List<Rect> marcas = new ArrayList<>();        // imágenes y firmas ya puestas
        private final Set<Segmento> usados = new HashSet<>();

        AnalisisPagina(int numero, Rect pagina, ExtractorPagina ex, List<Rect> firmados, double tope) {
            this.numero = numero;
            this.pagina = pagina;
            this.limite = pagina.inset(BORDE_PAGINA);
            this.ex = ex;
            this.tope = tope;
            armarTexto();
            bordes.addAll(ex.horizontales);
            bordes.addAll(ex.verticales);
            bordes.addAll(lineasTexto);
            obstaculos.addAll(ex.formas);
            marcas.addAll(firmados);
            // Imágenes que cubren media página o más son fondos o membretes: no ocupan
            for (Rect im : ex.imagenes) if (im.area() < pagina.area() * 0.5f) marcas.add(im);
            obstaculos.addAll(marcas);
        }

        List<Candidato> candidatos() {
            List<Candidato> out = new ArrayList<>();
            out.addAll(porLineas());
            out.addAll(porRecuadros());   // antes que las etiquetas: un rótulo dentro de un recuadro es del recuadro
            out.addAll(porEtiquetas());
            return out;
        }

        // ---- Texto: glifos → líneas → segmentos ----

        private void armarTexto() {
            List<Glifo> tinta = new ArrayList<>();
            for (Glifo g : ex.glifos) if (!g.blanco()) tinta.add(g);
            tinta.sort(Comparator.comparingDouble((Glifo g) -> -g.base()).thenComparingDouble(g -> g.caja().x0()));

            List<List<Glifo>> lineas = new ArrayList<>();
            List<Glifo> linea = null;
            float base = 0;
            for (Glifo g : tinta) {
                if (linea == null || Math.abs(g.base() - base) > 0.35f * Math.max(g.alto(), 4f)) {
                    linea = new ArrayList<>();
                    lineas.add(linea);
                    base = g.base();
                }
                linea.add(g);
            }
            for (List<Glifo> l : lineas) {
                l.sort(Comparator.comparingDouble(g -> g.caja().x0()));
                partir(l);
            }
        }

        /** Parte una línea en frases y saca las rayas "_____" como líneas de firma. */
        private void partir(List<Glifo> l) {
            List<Glifo> actual = new ArrayList<>();
            List<Glifo> raya = new ArrayList<>();
            for (Glifo g : l) {
                if ("_".equals(g.texto())) {
                    // Dos rayas en el mismo renglón ("C.I. ____   Firma ____") son dos líneas distintas
                    if (!raya.isEmpty() && g.caja().x0() - raya.get(raya.size() - 1).caja().x1() > 1.2f * g.alto()) {
                        cerrarRaya(raya, actual);
                    }
                    raya.add(g);
                    continue;
                }
                cerrarRaya(raya, actual);
                if (!actual.isEmpty()) {
                    Glifo prev = actual.get(actual.size() - 1);
                    if (g.caja().x0() - prev.caja().x1() > 1.2f * Math.max(g.alto(), prev.alto())) {
                        cerrar(actual);
                    }
                }
                actual.add(g);
            }
            cerrarRaya(raya, actual);
            cerrar(actual);
        }

        private void cerrarRaya(List<Glifo> raya, List<Glifo> actual) {
            if (raya.isEmpty()) return;
            if (raya.size() >= 4) {
                cerrar(actual);
                float b = raya.get(0).base();
                lineasTexto.add(new Rect(raya.get(0).caja().x0(), b - 1.5f, raya.get(raya.size() - 1).caja().x1(), b));
            } else {
                actual.addAll(raya);
            }
            raya.clear();
        }

        private void cerrar(List<Glifo> gs) {
            if (gs.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            Rect caja = gs.get(0).caja();
            Glifo prev = null;
            for (Glifo g : gs) {
                if (prev != null && g.caja().x0() - prev.caja().x1() > 0.15f * g.alto()) sb.append(' ');
                sb.append(g.texto());
                caja = caja.union(g.caja());
                obstaculos.add(g.caja());
                prev = g;
            }
            String texto = sb.toString().trim();
            segmentos.add(new Segmento(texto, normalizar(texto), caja));
            gs.clear();
        }

        // ---- Líneas de firma ----

        private List<Candidato> porLineas() {
            List<Rect> todas = new ArrayList<>(fusionar(ex.horizontales));
            todas.addAll(lineasTexto);
            List<Candidato> out = new ArrayList<>();
            for (Rect l : todas) {
                if (l.w() < 50 || l.w() > pagina.w() * 0.6f) continue;   // muy corta o regla de tabla
                if (esDeTabla(l) || cubierta(l, 4) >= 0.3f) continue;   // borde de tabla o texto subrayado
                if (yaFirmada(l)) continue;

                Segmento izquierda = segmentos.stream()
                    .filter(s -> s.caja().x1() <= l.x0() + 2 && s.caja().x1() >= l.x0() - 60
                        && s.caja().y0() <= l.y1() + 4 && s.caja().y1() >= l.y0() - 4)
                    .max(Comparator.comparingDouble(s -> s.caja().x1())).orElse(null);
                boolean firmaAlLado = izquierda != null && esRotuloDeFirma(izquierda);
                List<Segmento> debajo = firmaAlLado ? List.of() : segmentos.stream()
                    .filter(s -> s.caja().y1() <= l.y0() + 1 && s.caja().y1() >= l.y0() - 30
                        && s.caja().solapeX(l) >= 0.3f * Math.min(s.caja().w(), l.w()))
                    .sorted(Comparator.comparingDouble(s -> -s.caja().y1()))
                    .limit(2).toList();
                // Una raya con su propio rótulo a la izquierda ("C.I.: ____") no hereda el de arriba
                Segmento encima = izquierda != null ? null : segmentos.stream()
                    .filter(s -> s.caja().y0() >= l.y1() && s.caja().y0() <= l.y1() + 90
                        && s.caja().solapeX(l) > 0 && esRotuloDeFirma(s) && cortos(s))
                    .min(Comparator.comparingDouble(s -> s.caja().y0())).orElse(null);

                boolean clave = debajo.stream().anyMatch(s -> CLAVE.matcher(s.norm()).matches())
                    || (izquierda != null && CLAVE.matcher(izquierda.norm()).matches()) || encima != null;
                // Texto escrito sobre la raya: es un campo ya lleno (un número de cédula), salvo que el
                // rótulo diga que es para firmar (algunos formatos ponen el nombre sobre la línea)
                boolean rotuloDeFirma = debajo.stream().anyMatch(DetectorFirmas::esRotuloDeFirma)
                    || (izquierda != null && esRotuloDeFirma(izquierda)) || encima != null;
                if (cubierta(l, 12) >= 0.3f && !rotuloDeFirma) continue;
                double confianza = 0.55 + (clave ? 0.3 : 0) + (!debajo.isEmpty() ? 0.1 : 0);

                // Centrado o al inicio de la línea según cómo esté escrito el nombre debajo;
                // "Firma: ____" empieza donde empieza la raya
                Alineacion al = firmaAlLado ? Alineacion.INICIO
                    : alineacion(l, !debajo.isEmpty() ? debajo : encima != null ? List.of(encima) : List.of(), Alineacion.CENTRADO);
                DoubleFunction<Rect> sobreLinea = al == Alineacion.CENTRADO
                    ? s -> centradoSobre(l.cx(), l.y1() + AIRE, s)
                    : s -> alineadoSobre(l.x0(), l.y1() + AIRE, s);

                // El sello va sobre la línea, reducido si hace falta; solo si ni al mínimo
                // entra (renglones muy juntos) se pasa a la derecha de la línea
                Ajuste a = ajustar(sobreLinea, rango(-60, 60, 4), rango(0, 40, 2), limite);
                boolean alLado = false;
                if (a == null) {
                    a = ajustar(s -> aLaDerecha(l.x1() + AIRE * 2, l.cy(), s), rango(0, 120, 4), rango(-20, 30, 2), limite);
                    alLado = a != null;
                    al = Alineacion.INICIO;
                }
                if (a == null && !rotuloDeFirma) continue;

                usados.addAll(debajo);
                if (izquierda != null) usados.add(izquierda);
                if (encima != null) usados.add(encima);
                StringBuilder motivo = new StringBuilder("Línea de firma");
                if (!debajo.isEmpty()) {
                    motivo.append(" sobre «").append(String.join(" · ", debajo.stream().map(Segmento::texto).toList()))
                        .append("»");
                }
                if (izquierda != null) motivo.append(" junto a «").append(izquierda.texto()).append("»");
                if (encima != null && debajo.isEmpty()) motivo.append(" bajo «").append(encima.texto()).append("»");
                if (a == null) {
                    // Hay una línea de firma clara pero el sello no entra sin tapar texto
                    Rect sello = dentro(sobreLinea.apply(StampGeometry.MIN_SCALE), limite);
                    motivo.append(": no hay espacio libre para el sello");
                    out.add(new Candidato(0, numero, Tipo.LINEA, recortar(motivo.toString()), redondear(confianza * 0.5),
                        StampGeometry.MIN_SCALE, "NO_CABE", al, Caja.de(sello), Caja.de(sello)));
                    continue;
                }
                if (alLado) motivo.append(" (a la derecha, encima no hay espacio)");
                out.add(candidato(Tipo.LINEA, recortar(motivo.toString()), Math.min(confianza, 0.95), a, al));
            }
            return out;
        }

        /** Une trazos horizontales consecutivos de la misma altura (líneas dibujadas por partes). */
        private static List<Rect> fusionar(List<Rect> hs) {
            List<Rect> orden = new ArrayList<>(hs);
            orden.sort(Comparator.comparingDouble((Rect r) -> Math.round(r.cy())).thenComparingDouble(Rect::x0));
            List<Rect> out = new ArrayList<>();
            for (Rect r : orden) {
                Rect ult = out.isEmpty() ? null : out.get(out.size() - 1);
                if (ult != null && Math.abs(ult.cy() - r.cy()) < 1f && r.x0() - ult.x1() < 4f) {
                    out.set(out.size() - 1, ult.union(r));
                } else {
                    out.add(r);
                }
            }
            return out;
        }

        /** Un borde de tabla toca una vertical en alguno de sus extremos. */
        private boolean esDeTabla(Rect l) {
            for (Rect v : ex.verticales) {
                boolean alturaOk = v.y0() - 2 <= l.cy() && l.cy() <= v.y1() + 2;
                if (!alturaOk) continue;
                if (Math.abs(v.cx() - l.x0()) <= 2.5f || Math.abs(v.cx() - l.x1()) <= 2.5f) return true;
            }
            return false;
        }

        /** Ya hay una firma (imagen o campo firmado) sobre la línea. */
        private boolean yaFirmada(Rect l) {
            for (Rect m : marcas) {
                if (m.solapeX(l) >= 0.3f * Math.min(l.w(), m.w()) && m.y0() >= l.y1() - 8 && m.y0() <= l.y1() + 40) return true;
            }
            return false;
        }

        /** Mueve un rectángulo lo justo para que quede dentro del marco. */
        private static Rect dentro(Rect r, Rect marco) {
            float dx = r.x0() < marco.x0() ? marco.x0() - r.x0() : Math.min(0, marco.x1() - r.x1());
            float dy = r.y0() < marco.y0() ? marco.y0() - r.y0() : Math.min(0, marco.y1() - r.y1());
            return r.mover(dx, dy);
        }

        /** Fracción del largo de la línea con letras apoyadas a menos de {@code alto} puntos por encima. */
        private float cubierta(Rect l, float alto) {
            float cubierto = 0;
            for (Glifo g : ex.glifos) {
                if (g.blanco() || "_".equals(g.texto())) continue;
                if (g.caja().y0() >= l.y1() - 3 && g.caja().y0() <= l.y1() + alto) cubierto += g.caja().solapeX(l);
            }
            return cubierto / l.w();
        }

        // ---- Etiquetas sin línea ----

        private enum Lado { ARRIBA, ABAJO, DERECHA }

        private List<Candidato> porEtiquetas() {
            List<Candidato> out = new ArrayList<>();
            for (Segmento s : segmentos) {
                if (usados.contains(s) || !cortos(s) || !CLAVE.matcher(s.norm()).matches()
                    || SOLO_REFUERZO.matcher(s.norm()).matches()) continue;
                Rect c = s.caja();
                // Cada rótulo tiene su lado: "Atentamente" o "Elaborado por" llevan la firma debajo;
                // "Firma:" a la derecha o encima; el resto ("Firma del cliente", "El contratista") encima
                List<Lado> lados = new ArrayList<>();
                if (DEBAJO.matcher(s.norm()).matches()) lados.add(Lado.ABAJO);
                else if (FIRMA_CON_DOS_PUNTOS.matcher(s.norm()).matches()) { lados.add(Lado.DERECHA); lados.add(Lado.ARRIBA); }
                else lados.add(Lado.ARRIBA);

                // El sello sigue la alineación del bloque: centrado si el rótulo está centrado
                // (en su celda o en la página), al inicio del rótulo si el texto va a la izquierda
                Rect celda = celdaDe(c);
                Alineacion al = alineacionDeRotulo(s, celda);
                float centro = celda != null && al == Alineacion.CENTRADO ? celda.cx() : c.cx();
                DoubleFunction<Rect> arriba = al == Alineacion.CENTRADO
                    ? e -> centradoSobre(centro, c.y1() + AIRE, e) : e -> alineadoSobre(c.x0(), c.y1() + AIRE, e);
                DoubleFunction<Rect> abajo = al == Alineacion.CENTRADO
                    ? e -> centradoBajo(centro, c.y0() - AIRE, e) : e -> alineadoBajo(c.x0(), c.y0() - AIRE, e);

                // En una tabla el sello no sale de la columna de su rótulo
                Rect zona = celda != null ? celda : limite;
                Ajuste mejor = null;
                Alineacion alMejor = al;
                for (Lado lado : lados) {
                    Ajuste a = switch (lado) {
                        case ARRIBA -> ajustar(arriba, rango(-40, 120, 4), rango(0, 30, 2), zona);
                        case ABAJO -> ajustar(abajo, rango(-40, 120, 4), rango(-45, 0, 2), zona);
                        case DERECHA -> ajustar(e -> aLaDerecha(c.x1() + AIRE * 2, c.cy(), e), rango(0, 80, 4), rango(-12, 12, 2), zona);
                    };
                    if (a != null && lado == Lado.DERECHA) alMejor = Alineacion.INICIO;
                    else if (a != null) alMejor = al;
                    // El lado preferido gana si el sello entra, aunque sea reducido
                    if (a != null) { mejor = a; break; }
                }
                Lado preferido = lados.get(0);
                Rect zonaPreferida = preferido == Lado.ABAJO ? new Rect(c.x0() - 40, c.y0() - 90, c.x1() + 40, c.y0())
                    : preferido == Lado.ARRIBA ? new Rect(c.x0() - 40, c.y1(), c.x1() + 40, c.y1() + 90)
                    : new Rect(c.x1(), c.y0() - 20, c.x1() + 200, c.y1() + 20);
                if (marcas.stream().anyMatch(m -> m.choca(zonaPreferida, 0))) continue;   // ahí ya hay una firma

                String motivo = "Junto a «" + s.texto() + "»";
                double confianza = s.norm().startsWith("firma") ? 0.7 : 0.6;
                if (mejor == null && preferido == Lado.ABAJO && !enTabla(c)) {
                    // Cierre de carta sin hueco ("Atentamente," y el nombre debajo): el hueco libre más
                    // cercano al bloque de firma, al lado del nombre o debajo de los datos de contacto
                    mejor = ajustar(abajo, rango(-40, 300, 4), rango(-160, 0, 4), limite);
                    motivo = "Cerca de «" + s.texto() + "» (no hay hueco justo debajo)";
                    confianza = 0.5;
                }
                if (mejor == null) {
                    // Rótulo claro (p. ej. una celda «Elaborado por» de una tabla) donde el sello no entra
                    Rect sello = dentro(switch (preferido) {
                        case ABAJO -> abajo.apply(StampGeometry.MIN_SCALE);
                        case ARRIBA -> arriba.apply(StampGeometry.MIN_SCALE);
                        case DERECHA -> aLaDerecha(c.x1() + AIRE * 2, c.cy(), StampGeometry.MIN_SCALE);
                    }, limite);
                    out.add(new Candidato(0, numero, Tipo.ETIQUETA,
                        recortar(motivo + ": no hay espacio libre para el sello"), 0.3,
                        StampGeometry.MIN_SCALE, "NO_CABE", preferido == Lado.DERECHA ? Alineacion.INICIO : al,
                        Caja.de(sello), Caja.de(sello)));
                    continue;
                }
                out.add(candidato(Tipo.ETIQUETA, recortar(motivo), confianza, mejor, alMejor));
            }
            return out;
        }

        /** El texto está entre dos bordes verticales: es una celda de tabla. */
        private boolean enTabla(Rect c) {
            boolean izq = false, der = false;
            for (Rect v : ex.verticales) {
                if (v.y0() > c.cy() || v.y1() < c.cy()) continue;
                if (v.x1() <= c.x0() + 2 && c.x0() - v.x1() < 300) izq = true;
                if (v.x0() >= c.x1() - 2 && v.x0() - c.x1() < 300) der = true;
            }
            return izq && der;
        }

        /** Rótulos, no párrafos: pocas palabras. */
        private static boolean cortos(Segmento s) {
            return s.texto().length() <= 45 && s.norm().split(" ").length <= 6;
        }

        // ---- Recuadros vacíos ----

        private List<Candidato> porRecuadros() {
            List<Candidato> out = new ArrayList<>();
            for (Rect r : ex.recuadros) {
                if (r.w() < 60 || r.h() < 25 || r.w() > pagina.w() * 0.8f) continue;
                List<Segmento> dentro = segmentos.stream().filter(s -> r.contiene(s.caja())).toList();
                boolean clave = dentro.stream().anyMatch(s -> CLAVE.matcher(s.norm()).matches());
                if (!dentro.isEmpty() && !clave) continue;   // recuadro con otro contenido
                if (dentro.stream().anyMatch(usados::contains)) continue;   // ya lo cubre una línea de firma
                Rect interior = r.inset(1.5f);
                Ajuste a = ajustar(e -> centradoEn(interior, e),
                    rango((int) -interior.w() / 2, (int) interior.w() / 2, 4),
                    rango((int) -interior.h() / 2, (int) interior.h() / 2, 2), interior);
                if (a == null) continue;
                usados.addAll(dentro);
                String motivo = clave ? "Recuadro de «" + dentro.get(0).texto() + "»" : "Recuadro vacío";
                out.add(candidato(Tipo.RECUADRO, recortar(motivo), clave ? 0.8 : 0.45, a, Alineacion.CENTRADO));
            }
            return out;
        }

        // ---- Ajuste del sello ----

        private record Ajuste(Rect sello, double escala, Rect libre) {}

        /** Corrimiento que no despega el sello de su lugar (ni de lado ni de su línea). */
        static final int EN_SU_LUGAR = 6;

        /**
         * Prueba escalas de mayor a menor y, para cada una, posiciones cerca de la
         * ideal. Primero en su lugar (corrimientos de hasta {@link #EN_SU_LUGAR}
         * puntos): si el espacio es corto el sello se achica ahí, hasta el mínimo.
         * Solo si ni así entra, se permite correrlo dentro de {@code dxs} × {@code dys}.
         */
        private Ajuste ajustar(DoubleFunction<Rect> ideal, int[] dxs, int[] dys, Rect zona) {
            int[] dxCerca = java.util.Arrays.stream(dxs).filter(d -> Math.abs(d) <= EN_SU_LUGAR).toArray();
            int[] dyCerca = java.util.Arrays.stream(dys).filter(d -> Math.abs(d) <= EN_SU_LUGAR).toArray();
            Ajuste a = dxCerca.length > 0 && dyCerca.length > 0 ? ajustarCon(ideal, dxCerca, dyCerca, zona) : null;
            return a != null ? a : ajustarCon(ideal, dxs, dys, zona);
        }

        private Ajuste ajustarCon(DoubleFunction<Rect> ideal, int[] dxs, int[] dys, Rect zona) {
            // Solo los obstáculos que pueden tocar alguna posición probada
            Rect busqueda = ideal.apply(tope).union(ideal.apply(StampGeometry.MIN_SCALE))
                .inset(-Math.max(abs(dxs), abs(dys)) - 4);
            List<Rect> cerca = obstaculos.stream().filter(o -> o.choca(busqueda, 0)).toList();
            List<Rect> bordesCerca = bordes.stream().filter(o -> o.choca(busqueda, 0)).toList();

            for (double s = tope; s >= StampGeometry.MIN_SCALE - 1e-9; s -= PASO_ESCALA) {
                Rect base = ideal.apply(s);
                Rect mejor = null;
                float dist = Float.MAX_VALUE;
                for (int dx : dxs) {
                    for (int dy : dys) {
                        float d = Math.abs(dx) + Math.abs(dy);
                        if (d >= dist) continue;
                        Rect r = base.mover(dx, dy);
                        if (!zona.contiene(r) || !limite.contiene(r)) continue;
                        if (cerca.stream().anyMatch(o -> o.choca(r, AIRE))) continue;
                        if (bordesCerca.stream().anyMatch(o -> o.choca(r, AIRE_BORDE))) continue;
                        mejor = r;
                        dist = d;
                    }
                }
                if (mejor != null) {
                    Rect fijo = Rect.conTamano(Math.round(mejor.x0()), Math.round(mejor.y0()), mejor.w(), mejor.h());
                    return new Ajuste(fijo, redondear(s), libre(fijo, zona));
                }
            }
            return null;
        }

        /** Hueco libre alrededor del sello: lo agranda por cada lado hasta topar. */
        private Rect libre(Rect sello, Rect zona) {
            Rect r = sello;
            Rect marco = zona.contiene(limite) ? limite : zona;
            boolean[] abierto = {true, true, true, true};
            for (int paso = 0; paso < 200 && (abierto[0] || abierto[1] || abierto[2] || abierto[3]); paso++) {
                for (int lado = 0; lado < 4; lado++) {
                    if (!abierto[lado]) continue;
                    Rect n = switch (lado) {
                        case 0 -> new Rect(r.x0() - 2, r.y0(), r.x1(), r.y1());
                        case 1 -> new Rect(r.x0(), r.y0(), r.x1() + 2, r.y1());
                        case 2 -> new Rect(r.x0(), r.y0() - 2, r.x1(), r.y1());
                        default -> new Rect(r.x0(), r.y0(), r.x1(), r.y1() + 2);
                    };
                    Rect prueba = n;
                    if (!marco.contiene(n) || obstaculos.stream().anyMatch(o -> o.choca(prueba, 0))
                        || bordes.stream().anyMatch(o -> o.choca(prueba, 0))) abierto[lado] = false;
                    else r = n;
                }
            }
            return r;
        }

        private Candidato candidato(Tipo tipo, String motivo, double confianza, Ajuste a, Alineacion al) {
            return new Candidato(0, numero, tipo, motivo, redondear(confianza), a.escala(), calidad(a.escala()),
                al, Caja.de(a.sello()), Caja.de(a.libre()));
        }

        // ---- Alineación ----

        /**
         * Compara el texto del bloque con el ancla (la línea): si el texto está
         * centrado respecto a ella, CENTRADO; si empieza donde empieza la línea,
         * INICIO. Sin texto, el valor por defecto.
         */
        static Alineacion alineacion(Rect ancla, List<Segmento> bloque, Alineacion porDefecto) {
            if (bloque.isEmpty()) return porDefecto;
            float tol = Math.max(4f, 0.05f * ancla.w());
            boolean inicio = bloque.stream().allMatch(s -> Math.abs(s.caja().x0() - ancla.x0()) <= tol);
            boolean centro = bloque.stream().allMatch(s -> Math.abs(s.caja().cx() - ancla.cx()) <= tol);
            if (centro) return Alineacion.CENTRADO;          // también si el texto es tan ancho como la línea
            if (inicio) return Alineacion.INICIO;
            double dInicio = bloque.stream().mapToDouble(s -> Math.abs(s.caja().x0() - ancla.x0())).average().orElse(0);
            double dCentro = bloque.stream().mapToDouble(s -> Math.abs(s.caja().cx() - ancla.cx())).average().orElse(0);
            return dCentro < dInicio ? Alineacion.CENTRADO : Alineacion.INICIO;
        }

        /**
         * Alineación de un rótulo: en una celda, centrado si el rótulo está centrado
         * en ella; fuera de tablas, según el bloque de texto al que pertenece
         * (renglones vecinos de la misma columna) o, si está solo, según los
         * márgenes del texto de la página.
         */
        private Alineacion alineacionDeRotulo(Segmento s, Rect celda) {
            Rect c = s.caja();
            if (celda != null) {
                float tol = Math.max(4f, 0.05f * celda.w());
                return Math.abs(c.cx() - celda.cx()) <= tol && Math.abs(c.x0() - celda.x0()) > tol
                    ? Alineacion.CENTRADO : Alineacion.INICIO;
            }
            // El bloque: renglones pegados y, además, el más cercano arriba y abajo aunque haya
            // un hueco (en un cierre, el hueco entre "Atentamente" y el nombre es el de la firma)
            List<Segmento> bloque = new ArrayList<>(bloqueDe(s));
            for (int dir : new int[]{-1, 1}) {
                segmentos.stream()
                    .filter(o -> !bloque.contains(o) && o.caja().solapeX(c) > 0)
                    .filter(o -> dir < 0 ? o.caja().y1() <= c.y0() && c.y0() - o.caja().y1() <= 100
                                         : o.caja().y0() >= c.y1() && o.caja().y0() - c.y1() <= 100)
                    .min(Comparator.comparingDouble(o -> dir < 0 ? c.y0() - o.caja().y1() : o.caja().y0() - c.y1()))
                    .ifPresent(bloque::add);
            }
            if (bloque.size() >= 2) {
                boolean inicio = bloque.stream().allMatch(b -> Math.abs(b.caja().x0() - c.x0()) <= 3);
                boolean centro = bloque.stream().allMatch(b -> Math.abs(b.caja().cx() - c.cx()) <= 4);
                if (centro && !inicio) return Alineacion.CENTRADO;
                if (inicio) return Alineacion.INICIO;
            }
            // Rótulo suelto: al margen izquierdo del texto → inicio; en el centro de la columna → centrado
            float izq = (float) segmentos.stream().mapToDouble(x -> x.caja().x0()).min().orElse(c.x0());
            float der = (float) segmentos.stream().mapToDouble(x -> x.caja().x1()).max().orElse(c.x1());
            if (Math.abs(c.x0() - izq) <= 6) return Alineacion.INICIO;
            boolean centrado = Math.abs(c.cx() - (izq + der) / 2) <= 10 || Math.abs(c.cx() - pagina.cx()) <= 10;
            return centrado ? Alineacion.CENTRADO : Alineacion.INICIO;
        }

        /** Renglones de la misma columna pegados al segmento (arriba y abajo), incluido él. */
        private List<Segmento> bloqueDe(Segmento s) {
            List<Segmento> bloque = new ArrayList<>(List.of(s));
            float alto = s.caja().h();
            boolean crecio = true;
            while (crecio) {
                crecio = false;
                for (Segmento o : segmentos) {
                    if (bloque.contains(o)) continue;
                    boolean vecino = bloque.stream().anyMatch(b -> b.caja().solapeX(o.caja()) > 0
                        && (Math.abs(o.caja().y1() - b.caja().y0()) <= 2.5f * alto
                            || Math.abs(b.caja().y1() - o.caja().y0()) <= 2.5f * alto));
                    if (vecino) { bloque.add(o); crecio = true; }
                }
                if (bloque.size() > 8) break;
            }
            return bloque;
        }

        /** La celda de tabla que contiene el rectángulo (entre los bordes verticales más cercanos), o null. */
        private Rect celdaDe(Rect c) {
            Rect izq = null, der = null;
            for (Rect v : ex.verticales) {
                if (v.y0() > c.cy() || v.y1() < c.cy()) continue;
                if (v.x1() <= c.x0() + 2 && (izq == null || v.x1() > izq.x1())) izq = v;
                if (v.x0() >= c.x1() - 2 && (der == null || v.x0() < der.x0())) der = v;
            }
            if (izq == null || der == null || der.x0() - izq.x1() > 400) return null;
            return new Rect(izq.x1(), Math.max(izq.y0(), der.y0()), der.x0(), Math.min(izq.y1(), der.y1()));
        }

        private static Rect centradoSobre(float cx, float bottom, double s) {
            float w = StampGeometry.width(s), h = StampGeometry.height(s);
            return Rect.conTamano(cx - w / 2, bottom, w, h);
        }

        private static Rect centradoBajo(float cx, float top, double s) {
            float w = StampGeometry.width(s), h = StampGeometry.height(s);
            return Rect.conTamano(cx - w / 2, top - h, w, h);
        }

        private static Rect alineadoSobre(float left, float bottom, double s) {
            return Rect.conTamano(left, bottom, StampGeometry.width(s), StampGeometry.height(s));
        }

        private static Rect alineadoBajo(float left, float top, double s) {
            float h = StampGeometry.height(s);
            return Rect.conTamano(left, top - h, StampGeometry.width(s), h);
        }

        private static Rect aLaDerecha(float left, float cy, double s) {
            float w = StampGeometry.width(s), h = StampGeometry.height(s);
            return Rect.conTamano(left, cy - h / 2, w, h);
        }

        private static Rect centradoEn(Rect zona, double s) {
            float w = StampGeometry.width(s), h = StampGeometry.height(s);
            return Rect.conTamano(zona.cx() - w / 2, zona.cy() - h / 2, w, h);
        }

        private static int[] rango(int desde, int hasta, int paso) {
            int n = (hasta - desde) / paso + 1;
            int[] out = new int[Math.max(n, 1)];
            for (int i = 0; i < out.length; i++) out[i] = desde + i * paso;
            return out;
        }

        private static int abs(int[] xs) {
            int m = 0;
            for (int x : xs) m = Math.max(m, Math.abs(x));
            return m;
        }

        private static String recortar(String s) {
            return s.length() <= 120 ? s : s.substring(0, 117) + "…";
        }
    }
}
