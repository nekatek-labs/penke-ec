package com.nekateklabs.penke.deteccion;

import com.nekateklabs.penke.deteccion.DetectorFirmas.Caja;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Candidato;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.PenkeStampPainter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Imagen de una página con los lugares de firma numerados, para que la persona
 * elija dónde firmar. En cada lugar que cabe se pinta el sello real de Penké
 * (con un nombre de ejemplo si aún no se conoce el certificado), al tamaño con
 * el que quedaría; encima, el número del candidato y un borde de color:
 * verde si cabe bien, ámbar si el sello se redujo y el QR queda pequeño, rojo punteado si no cabe.
 */
public final class VistaPrevia {

    public static final int DPI_DEFECTO = 100;
    public static final int DPI_MIN = 50;
    public static final int DPI_MAX = 200;

    static final Color BIEN = new Color(0x16A34A);
    static final Color PEQUENO = new Color(0xD97706);
    static final Color NO_CABE = new Color(0xDC2626);
    static final Color RECOMENDADO = new Color(0x2563EB);

    /** Algo que marcar en la página: un candidato o una posición elegida a mano. */
    public record Marca(String etiqueta, int pagina, Caja sello, String calidad, Caja espacioLibre, boolean destacada) {
        public static Marca de(Candidato c, Integer recomendado) {
            return new Marca(String.valueOf(c.id()), c.pagina(), c.sello(), c.calidad(), c.espacioLibre(),
                recomendado != null && recomendado == c.id());
        }
    }

    public record Imagen(byte[] png, int ancho, int alto, int pagina) {}

    private VistaPrevia() {}

    public static Imagen candidatos(Path pdf, int pagina, List<Candidato> candidatos, Integer recomendado,
                                    CertProfile perfil, int dpi) throws IOException {
        return generar(pdf, pagina, candidatos.stream().map(c -> Marca.de(c, recomendado)).toList(), perfil, dpi);
    }

    /**
     * @param perfil titular para el sello de muestra; null pinta un nombre de ejemplo
     * @param dpi    resolución de la imagen (se limita a 50–200)
     */
    public static Imagen generar(Path pdf, int pagina, List<Marca> marcas, CertProfile perfil, int dpi) throws IOException {
        return generar(pdf, pagina, marcas, perfil, dpi, null, 0);
    }

    /**
     * Como {@link #generar}, pero recortada alrededor de {@code foco} con
     * {@code margen} puntos de aire: muestra de cerca dónde queda el sello.
     */
    public static Imagen recorte(Path pdf, int pagina, List<Marca> marcas, CertProfile perfil, int dpi,
                                 Caja foco, int margen) throws IOException {
        return generar(pdf, pagina, marcas, perfil, dpi, foco, margen);
    }

    private static Imagen generar(Path pdf, int pagina, List<Marca> marcas, CertProfile perfil, int dpi,
                                  Caja foco, int margen) throws IOException {
        int resolucion = Math.max(DPI_MIN, Math.min(DPI_MAX, dpi));
        // Se trabaja sobre una copia en memoria: el sello de muestra nunca toca el archivo
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            if (pagina < 1 || pagina > doc.getNumberOfPages()) {
                throw new IllegalArgumentException("La página " + pagina + " no existe (el documento tiene "
                    + doc.getNumberOfPages() + ").");
            }
            List<Marca> enPagina = marcas.stream().filter(m -> m.pagina() == pagina).toList();
            PDPage page = doc.getPage(pagina - 1);
            pintarSellos(doc, page, enPagina, perfil);

            BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(pagina - 1, resolucion, ImageType.RGB);
            dibujarMarcas(img, page, enPagina, resolucion / 72f);
            if (foco != null) {
                Caja zona = new Caja(foco.left() - margen, foco.bottom() - margen,
                    foco.width() + 2 * margen, foco.height() + 2 * margen);
                Rectangle r = enImagen(transformacion(page, resolucion / 72f), zona)
                    .intersection(new Rectangle(0, 0, img.getWidth(), img.getHeight()));
                if (!r.isEmpty()) img = img.getSubimage(r.x, r.y, r.width, r.height);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return new Imagen(out.toByteArray(), img.getWidth(), img.getHeight(), pagina);
        }
    }

    // ---- Sello de muestra dentro del PDF ----

    private static void pintarSellos(PDDocument doc, PDPage page, List<Marca> marcas, CertProfile perfil) throws IOException {
        CertProfile titular = perfil != null ? perfil
            : new CertProfile(CertProfile.Tipo.PERSONA_NATURAL, "NOMBRE DEL FIRMANTE", "", "", "", "");
        PenkeStampPainter painter = new PenkeStampPainter(titular,
            ZonedDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'xxx")),
            "https://penke.nekateklabs.com/v/vista-previa");
        PDExtendedGraphicsState translucido = new PDExtendedGraphicsState();
        translucido.setStrokingAlphaConstant(0.85f);
        translucido.setNonStrokingAlphaConstant(0.85f);

        try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
            for (Marca m : marcas) {
                if ("NO_CABE".equals(m.calidad())) continue;
                Caja s = m.sello();
                cs.saveGraphicsState();
                cs.setGraphicsStateParameters(translucido);
                cs.transform(Matrix.getTranslateInstance(s.left(), s.bottom()));
                painter.paint(doc, cs, s.width(), s.height());
                cs.restoreGraphicsState();
            }
        }
    }

    // ---- Números y bordes encima de la imagen ----

    private static void dibujarMarcas(BufferedImage img, PDPage page, List<Marca> marcas, float k) {
        AffineTransform t = transformacion(page, k);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            float escalaUi = Math.max(1f, k / (100f / 72f));   // trazos y números proporcionales a la resolución

            for (Marca m : marcas) {
                Color color = m.destacada() ? RECOMENDADO
                    : switch (m.calidad()) { case "BIEN" -> BIEN; case "QR_PEQUENO", "QR_MUY_PEQUENO" -> PEQUENO; default -> NO_CABE; };
                Rectangle r = enImagen(t, m.sello());
                g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 28));
                g.fill(r);
                boolean noCabe = "NO_CABE".equals(m.calidad());
                g.setColor(color);
                g.setStroke(noCabe
                    ? new BasicStroke(2f * escalaUi, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                        new float[]{6f * escalaUi, 4f * escalaUi}, 0f)
                    : new BasicStroke((m.destacada() ? 3f : 2f) * escalaUi));
                g.draw(r);
                insignia(g, m.etiqueta() + (m.destacada() ? " ★" : ""), r.x, r.y, color, escalaUi);
            }
        } finally {
            g.dispose();
        }
    }

    /** Círculo (o píldora) con el número, apoyado en la esquina superior izquierda del sello. */
    private static void insignia(Graphics2D g, String texto, int x, int y, Color color, float escalaUi) {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.round(13 * escalaUi)));
        FontMetrics fm = g.getFontMetrics();
        int alto = Math.round(22 * escalaUi);
        int ancho = Math.max(alto, fm.stringWidth(texto) + Math.round(12 * escalaUi));
        int bx = Math.max(0, x - alto / 3), by = Math.max(0, y - alto / 2);
        g.setColor(color);
        g.fillRoundRect(bx, by, ancho, alto, alto, alto);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(1.5f * escalaUi));
        g.drawRoundRect(bx, by, ancho, alto, alto, alto);
        g.drawString(texto, bx + (ancho - fm.stringWidth(texto)) / 2, by + (alto + fm.getAscent() - fm.getDescent()) / 2);
    }

    /**
     * De puntos de la página a píxeles de la imagen, igual que PDFRenderer:
     * se recorta por el CropBox, se invierte el eje y y se aplica /Rotate.
     */
    static AffineTransform transformacion(PDPage page, float k) {
        PDRectangle box = page.getCropBox();
        float w = box.getWidth() * k, h = box.getHeight() * k;
        int rot = ((page.getRotation() % 360) + 360) % 360;
        AffineTransform t = new AffineTransform();
        switch (rot) {
            case 90 -> t.translate(h, 0);
            case 180 -> t.translate(w, h);
            case 270 -> t.translate(0, w);
            default -> { }
        }
        t.rotate(Math.toRadians(rot));
        t.scale(k, k);
        t.translate(0, box.getUpperRightY());
        t.scale(1, -1);
        t.translate(-box.getLowerLeftX(), 0);
        return t;
    }

    static Rectangle enImagen(AffineTransform t, Caja c) {
        Point2D a = t.transform(new Point2D.Float(c.left(), c.bottom()), null);
        Point2D b = t.transform(new Point2D.Float(c.left() + c.width(), c.bottom() + c.height()), null);
        int x0 = (int) Math.round(Math.min(a.getX(), b.getX())), y0 = (int) Math.round(Math.min(a.getY(), b.getY()));
        int x1 = (int) Math.round(Math.max(a.getX(), b.getX())), y1 = (int) Math.round(Math.max(a.getY(), b.getY()));
        return new Rectangle(x0, y0, x1 - x0, y1 - y0);
    }
}
