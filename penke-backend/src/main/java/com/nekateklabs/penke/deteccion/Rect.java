package com.nekateklabs.penke.deteccion;

/** Rectángulo en puntos PDF del espacio de la página (origen abajo a la izquierda). */
public record Rect(float x0, float y0, float x1, float y1) {

    public static Rect of(float ax, float ay, float bx, float by) {
        return new Rect(Math.min(ax, bx), Math.min(ay, by), Math.max(ax, bx), Math.max(ay, by));
    }

    public static Rect conTamano(float left, float bottom, float w, float h) {
        return new Rect(left, bottom, left + w, bottom + h);
    }

    public float w()  { return x1 - x0; }
    public float h()  { return y1 - y0; }
    public float cx() { return (x0 + x1) / 2; }
    public float cy() { return (y0 + y1) / 2; }
    public float area() { return Math.max(0, w()) * Math.max(0, h()); }

    public Rect mover(float dx, float dy) { return new Rect(x0 + dx, y0 + dy, x1 + dx, y1 + dy); }

    public Rect inset(float d) { return new Rect(x0 + d, y0 + d, x1 - d, y1 - d); }

    public Rect union(Rect o) {
        return new Rect(Math.min(x0, o.x0), Math.min(y0, o.y0), Math.max(x1, o.x1), Math.max(y1, o.y1));
    }

    /** Se tocan con área positiva, dejando {@code margen} de aire alrededor. */
    public boolean choca(Rect o, float margen) {
        return x0 < o.x1 + margen && o.x0 < x1 + margen && y0 < o.y1 + margen && o.y0 < y1 + margen;
    }

    public boolean contiene(Rect o) {
        return o.x0 >= x0 - 0.01f && o.x1 <= x1 + 0.01f && o.y0 >= y0 - 0.01f && o.y1 <= y1 + 0.01f;
    }

    /** Ancho de la parte común en x (0 si no se solapan). */
    public float solapeX(Rect o) {
        return Math.max(0, Math.min(x1, o.x1) - Math.max(x0, o.x0));
    }

    public float interseccion(Rect o) {
        float w = Math.min(x1, o.x1) - Math.max(x0, o.x0);
        float h = Math.min(y1, o.y1) - Math.max(y0, o.y0);
        return w > 0 && h > 0 ? w * h : 0;
    }
}
