package ec.gob.firmadigital.api;

/**
 * Motores de firma disponibles y la geometría de su sello en puntos PDF.
 * El contrato con el frontend es siempre lower-left + ancho × alto.
 */
public enum SigningEngine {
    /** Librería oficial FirmaEC 5.1.0: sello calibrado de 110 × 36 pt. */
    FIRMAEC("firmaec", StampGeometry.WIDTH_PT, StampGeometry.HEIGHT_PT),
    /** Motor propio (PDFBox): sello con datos de empresa y espacio para QR. */
    PENKE("penke", 170, 56);

    public final String id;
    public final int widthPt;
    public final int heightPt;

    SigningEngine(String id, int widthPt, int heightPt) {
        this.id = id;
        this.widthPt = widthPt;
        this.heightPt = heightPt;
    }

    /** null o vacío → motor por defecto; valor desconocido → null. */
    public static SigningEngine fromId(String id) {
        if (id == null || id.isBlank()) return defaultEngine();
        for (SigningEngine e : values()) if (e.id.equalsIgnoreCase(id.trim())) return e;
        return null;
    }

    /** PENKE_MOTOR_FIRMA permite probar el motor Penke sin cambiar el frontend. */
    public static SigningEngine defaultEngine() {
        String env = System.getenv("PENKE_MOTOR_FIRMA");
        if (env != null) {
            for (SigningEngine e : values()) if (e.id.equalsIgnoreCase(env.trim())) return e;
        }
        return FIRMAEC;
    }
}
