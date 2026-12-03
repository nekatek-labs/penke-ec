package com.nekateklabs.penke.deteccion;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Recorre el contenido de una página y anota dónde hay tinta: cada glifo con
 * su texto, trazos horizontales y verticales finos (líneas de firma, bordes de
 * tablas), recuadros dibujados, imágenes y otras formas. Todo en coordenadas
 * de la página, las mismas que usa el firmador para colocar el sello.
 */
final class ExtractorPagina extends PDFGraphicsStreamEngine {

    /** Un carácter dibujado: texto, caja aproximada, línea base y alto de letra. */
    record Glifo(String texto, Rect caja, float base, float alto) {
        boolean blanco() { return texto.isBlank(); }
    }

    /** Grosor máximo para considerar un trazo como línea. */
    static final float FINO = 3f;

    final List<Glifo> glifos = new ArrayList<>();
    final List<Rect> horizontales = new ArrayList<>();
    final List<Rect> verticales = new ArrayList<>();
    final List<Rect> recuadros = new ArrayList<>();
    final List<Rect> imagenes = new ArrayList<>();
    final List<Rect> formas = new ArrayList<>();

    private final float areaPagina;
    private final List<List<Point2D>> subtrazos = new ArrayList<>();
    private final List<Boolean> esRectangulo = new ArrayList<>();
    private List<Point2D> actual;

    ExtractorPagina(PDPage page) {
        super(page);
        this.areaPagina = page.getCropBox().getWidth() * page.getCropBox().getHeight();
    }

    void procesar() throws IOException {
        processPage(getPage());
    }

    // ---- Texto ----

    @Override
    protected void showGlyph(Matrix trm, PDFont font, int code, Vector desplazamiento) throws IOException {
        String texto = font.toUnicode(code);
        if (texto == null) texto = "?";
        float w = desplazamiento.getX();
        // Caja del glifo en espacio de texto: de -0.22 (bajo la línea base) a 0.78 (altura de mayúsculas)
        Point2D a = trm.transformPoint(0, -0.22f), b = trm.transformPoint(w, -0.22f);
        Point2D c = trm.transformPoint(w, 0.78f), d = trm.transformPoint(0, 0.78f);
        Rect caja = caja(a, b, c, d);
        float base = (float) trm.transformPoint(0, 0).getY();
        glifos.add(new Glifo(texto, caja, base, Math.max(caja.h(), 1f)));
    }

    // ---- Imágenes ----

    @Override
    public void drawImage(PDImage pdImage) {
        Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
        imagenes.add(caja(ctm.transformPoint(0, 0), ctm.transformPoint(1, 0),
            ctm.transformPoint(1, 1), ctm.transformPoint(0, 1)));
    }

    // ---- Trazados ----

    @Override
    public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
        List<Point2D> r = new ArrayList<>(List.of(p0, p1, p2, p3, p0));
        subtrazos.add(r);
        esRectangulo.add(true);
        actual = null;
    }

    @Override
    public void moveTo(float x, float y) {
        actual = new ArrayList<>();
        actual.add(new Point2D.Float(x, y));
        subtrazos.add(actual);
        esRectangulo.add(false);
    }

    @Override
    public void lineTo(float x, float y) {
        if (actual == null) moveTo(x, y);
        else actual.add(new Point2D.Float(x, y));
    }

    @Override
    public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        if (actual == null) moveTo(x1, y1);
        actual.add(new Point2D.Float(x1, y1));
        actual.add(new Point2D.Float(x2, y2));
        actual.add(new Point2D.Float(x3, y3));
    }

    @Override
    public Point2D getCurrentPoint() {
        return actual != null && !actual.isEmpty() ? actual.get(actual.size() - 1) : new Point2D.Float();
    }

    @Override
    public void closePath() {
        if (actual != null && !actual.isEmpty()) actual.add(actual.get(0));
    }

    @Override
    public void endPath() { limpiar(); }

    @Override
    public void strokePath() { pintar(true); }

    @Override
    public void fillPath(int windingRule) { pintar(false); }

    @Override
    public void fillAndStrokePath(int windingRule) { pintar(true); }

    @Override
    public void clip(int windingRule) { /* el recorte no deja tinta */ }

    @Override
    public void shadingFill(COSName shadingName) { /* degradados de fondo: no ocupan */ }

    private void limpiar() {
        subtrazos.clear();
        esRectangulo.clear();
        actual = null;
    }

    private void pintar(boolean trazo) {
        float grosor = 0;
        if (trazo) {
            Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
            grosor = Math.max(0.5f, getGraphicsState().getLineWidth() * Math.abs(ctm.getScalingFactorY()));
        }
        boolean blanco = !trazo && rellenoBlanco();
        for (int i = 0; i < subtrazos.size(); i++) {
            List<Point2D> pts = subtrazos.get(i);
            if (pts.size() < 2) continue;
            Rect r = caja(pts.toArray(new Point2D[0]));
            if (trazo) r = r.inset(-grosor / 2);
            if (blanco) continue;

            if (r.h() <= FINO && r.w() >= FINO) {
                horizontales.add(r);
            } else if (r.w() <= FINO && r.h() >= FINO) {
                verticales.add(r);
            } else if (trazo && (esRectangulo.get(i) || rectanguloAlineado(pts))) {
                // Recuadro: solo sus bordes ocupan; el interior queda libre
                recuadros.add(r);
                float g = Math.max(grosor, 0.5f);
                horizontales.add(new Rect(r.x0(), r.y1() - g, r.x1(), r.y1()));
                horizontales.add(new Rect(r.x0(), r.y0(), r.x1(), r.y0() + g));
                verticales.add(new Rect(r.x0(), r.y0(), r.x0() + g, r.y1()));
                verticales.add(new Rect(r.x1() - g, r.y0(), r.x1(), r.y1()));
            } else if (r.area() < areaPagina * 0.3f) {
                // Rellenos grandes son fondos; los demás (sombreados, logos vectoriales) ocupan
                formas.add(r);
            }
        }
        limpiar();
    }

    private boolean rellenoBlanco() {
        try {
            return getGraphicsState().getNonStrokingColor().toRGB() == 0xFFFFFF;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean rectanguloAlineado(List<Point2D> pts) {
        if (pts.size() < 4 || pts.size() > 6) return false;
        for (int i = 1; i < pts.size(); i++) {
            Point2D a = pts.get(i - 1), b = pts.get(i);
            if (Math.abs(a.getX() - b.getX()) > 0.5 && Math.abs(a.getY() - b.getY()) > 0.5) return false;
        }
        return true;
    }

    private static Rect caja(Point2D... pts) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (Point2D p : pts) {
            x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY());
            x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY());
        }
        return new Rect((float) x0, (float) y0, (float) x1, (float) y1);
    }
}
