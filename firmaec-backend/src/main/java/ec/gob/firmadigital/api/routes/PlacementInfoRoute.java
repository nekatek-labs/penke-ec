package ec.gob.firmadigital.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfReader;
import ec.gob.firmadigital.api.SigningEngine;
import ec.gob.firmadigital.api.StampGeometry;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * POST /pdf/placement-info
 *
 * Devuelve las dimensiones reales de la página y la geometría del sello para
 * que el frontend pueda posicionar el overlay exactamente donde irá la firma.
 *
 * Request: { rutaDocumento, pagina?, estampado?, motor? }
 * Response: { page, stamp, defaultPosition }
 */
public class PlacementInfoRoute implements Handler {

    private final ObjectMapper mapper = new ObjectMapper();

    private static String str(Map<String, Object> body, String key, String def) {
        Object v = body.get(key);
        return v != null ? v.toString() : def;
    }

    private static int num(Map<String, Object> body, String key, int def) {
        Object v = body.get(key);
        if (v == null) return def;
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(v.toString()); } catch (Exception e) { return def; }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void handle(Context ctx) throws Exception {
        Map<String, Object> body = mapper.readValue(ctx.body(), Map.class);

        String rutaDocumento = str(body, "rutaDocumento", null);
        int    pagina        = num(body, "pagina", 1);
        String estampado     = str(body, "estampado", null);
        String motorId       = str(body, "motor", null);
        SigningEngine motor  = SigningEngine.fromId(motorId);

        if (rutaDocumento == null) {
            ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Falta campo obligatorio: rutaDocumento"));
            return;
        }
        if (motor == null) {
            ctx.status(400).json(Map.of("code", "INVALID_ENGINE", "error", "Motor de firma desconocido: " + motorId));
            return;
        }

        File docFile = new File(rutaDocumento);
        if (!docFile.exists()) {
            ctx.status(400).json(Map.of(
                "code", "DOCUMENT_NOT_FOUND",
                "error", "Documento no encontrado: " + rutaDocumento
            ));
            return;
        }

        float boxLeft, boxBottom, boxRight, boxTop;
        int   rotation, numPages;

        try (PdfDocument pdfDoc = new PdfDocument(new PdfReader(rutaDocumento))) {
            numPages = pdfDoc.getNumberOfPages();
            if (pagina < 1 || pagina > numPages) {
                ctx.status(400).json(Map.of(
                    "code",  "INVALID_PAGE",
                    "error", "Página " + pagina + " fuera de rango (documento tiene " + numPages + " páginas)"
                ));
                return;
            }
            PdfPage   page = pdfDoc.getPage(pagina);
            // CropBox define el área visible real; si no existe, usar MediaBox.
            // No se invierte por rotación: convertToPdfPoint() de PDF.js tampoco lo hace.
            Rectangle box = page.getCropBox();
            if (box == null) box = page.getMediaBox();
            rotation  = page.getRotation();
            boxLeft   = box.getLeft();
            boxBottom = box.getBottom();
            boxRight  = box.getRight();
            boxTop    = box.getTop();
        }

        // Posición por defecto: esquina inferior derecha con margen (lower-left).
        int defaultLeft   = Math.round(boxRight - motor.widthPt - StampGeometry.MARGIN_PT);
        int defaultBottom = Math.round(boxBottom + StampGeometry.MARGIN_PT);

        Map<String, Object> pageInfo = new HashMap<>();
        pageInfo.put("left",     boxLeft);
        pageInfo.put("bottom",   boxBottom);
        pageInfo.put("right",    boxRight);
        pageInfo.put("top",      boxTop);
        pageInfo.put("rotation", rotation);
        pageInfo.put("numPages", numPages);

        Map<String, Object> stampInfo = new HashMap<>();
        stampInfo.put("widthPt",  motor.widthPt);
        stampInfo.put("heightPt", motor.heightPt);
        stampInfo.put("engine",   motor.id);
        // Anclaje LOWER_LEFT confirmado inspeccionando /Rect vs puntoX,puntoY de una firma real
        // anchor=LOWER_LEFT: el contrato con el frontend es lower-left.
        // La conversión a UPPER_LEFT para FirmaEC ocurre en FirmarRoute.
        stampInfo.put("anchor", "LOWER_LEFT");
        stampInfo.put("type",   estampado != null ? estampado : "default");

        Map<String, Object> defaultPos = new HashMap<>();
        defaultPos.put("left",   defaultLeft);
        defaultPos.put("bottom", defaultBottom);

        Map<String, Object> resp = new HashMap<>();
        resp.put("page",            pageInfo);
        resp.put("stamp",           stampInfo);
        resp.put("defaultPosition", defaultPos);

        ctx.json(resp);
    }
}
