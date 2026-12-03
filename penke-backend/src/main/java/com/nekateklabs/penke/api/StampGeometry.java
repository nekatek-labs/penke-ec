package com.nekateklabs.penke.api;

/**
 * Geometría del sello de Penké en puntos PDF (lower-left + ancho × alto).
 * Espacio para el QR a la izquierda y los datos del titular a la derecha.
 *
 * El usuario puede escalar el sello de forma proporcional para adaptarlo al
 * espacio libre del documento; por debajo de ~0.75 el QR impreso puede
 * costar leerlo, y por debajo de MIN_SCALE deja de ser legible.
 *
 * MIN_SCALE = 0.40 deja un QR de ~7 mm que se lee impreso a 300 dpi (o
 * acercando el PDF en pantalla); a 0.35 ya falla. Lo comprueba
 * PenkeStampPainterTest.qr_a_escala_minima_se_lee_impreso.
 */
public final class StampGeometry {
    public static final int WIDTH_PT  = 170;
    public static final int HEIGHT_PT = 56;
    public static final int MARGIN_PT = 18;

    public static final double MIN_SCALE = 0.40;
    public static final double MAX_SCALE = 2.0;

    private StampGeometry() {}

    /** Escala dentro del rango permitido; valores no numéricos o ≤ 0 → 1. */
    public static double clampScale(double scale) {
        if (Double.isNaN(scale) || scale <= 0) return 1.0;
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
    }

    public static float width(double scale) {
        return (float) (WIDTH_PT * clampScale(scale));
    }

    public static float height(double scale) {
        return (float) (HEIGHT_PT * clampScale(scale));
    }
}
