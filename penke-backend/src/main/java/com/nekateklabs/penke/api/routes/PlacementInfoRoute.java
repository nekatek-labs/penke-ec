package com.nekateklabs.penke.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.api.StampGeometry;
import io.javalin.http.Context;
import io.javalin.http.Handler;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * POST /pdf/placement-info
 *
 * Devuelve las dimensiones reales de la página y la geometría del sello para
 * que el frontend pueda posicionar el overlay exactamente donde irá la firma.
 *
 * Request: { rutaDocumento, pagina?, estampado? }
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

        if (rutaDocumento == null) {
            ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Falta campo obligatorio: rutaDocumento"));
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

        PDRectangle box;
        int rotation, numPages;
        try (PDDocument pdfDoc = Loader.loadPDF(docFile)) {
            numPages = pdfDoc.getNumberOfPages();
            if (pagina < 1 || pagina > numPages) {
                ctx.status(400).json(Map.of(
                    "code",  "INVALID_PAGE",
                    "error", "Página " + pagina + " fuera de rango (documento tiene " + numPages + " páginas)"
                ));
                return;
            }
            PDPage page = pdfDoc.getPage(pagina - 1);
            // CropBox define el área visible real (PDFBox devuelve el MediaBox si no existe).
            // No se invierte por rotación: convertToPdfPoint() de PDF.js tampoco lo hace.
            box = page.getCropBox();
            rotation = page.getRotation();
        }

        // Posición por defecto: esquina inferior derecha con margen (lower-left).
        int defaultLeft   = Math.round(box.getUpperRightX() - StampGeometry.WIDTH_PT - StampGeometry.MARGIN_PT);
        int defaultBottom = Math.round(box.getLowerLeftY() + StampGeometry.MARGIN_PT);

        Map<String, Object> pageInfo = new HashMap<>();
        pageInfo.put("left",     box.getLowerLeftX());
        pageInfo.put("bottom",   box.getLowerLeftY());
        pageInfo.put("right",    box.getUpperRightX());
        pageInfo.put("top",      box.getUpperRightY());
        pageInfo.put("rotation", rotation);
        pageInfo.put("numPages", numPages);

        Map<String, Object> stampInfo = new HashMap<>();
        stampInfo.put("widthPt",  StampGeometry.WIDTH_PT);
        stampInfo.put("heightPt", StampGeometry.HEIGHT_PT);
        stampInfo.put("anchor",   "LOWER_LEFT");
        stampInfo.put("minScale", StampGeometry.MIN_SCALE);
        stampInfo.put("maxScale", StampGeometry.MAX_SCALE);
        stampInfo.put("type",     estampado != null ? estampado : "default");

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
