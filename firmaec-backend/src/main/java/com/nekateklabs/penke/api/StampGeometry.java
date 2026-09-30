package com.nekateklabs.penke.api;

/**
 * Geometría del sello de Penké en puntos PDF (lower-left + ancho × alto).
 * Espacio para el QR a la izquierda y los datos del titular a la derecha.
 */
public final class StampGeometry {
    public static final int WIDTH_PT  = 170;
    public static final int HEIGHT_PT = 56;
    public static final int MARGIN_PT = 18;

    private StampGeometry() {}
}
