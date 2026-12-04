package com.nekateklabs.penke.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.service.PdfSignatureVerifier;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * POST /verificar { rutaDocumento }
 * → { firmas: [{ cedula, firmante, entidad, fecha, estado, razon, aviso,
 *                integra, certificadoEstado, certificadoDetalle, selloTiempo }],
 *     docValido, sinCambiosPosteriores }
 */
public class VerificarRoute implements Handler {

    private final ObjectMapper mapper = new ObjectMapper();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    @Override
    @SuppressWarnings("unchecked")
    public void handle(Context ctx) throws Exception {
        Map<String, Object> body = mapper.readValue(ctx.body(), Map.class);
        String rutaDocumento = body.get("rutaDocumento") != null ? body.get("rutaDocumento").toString() : null;

        if (rutaDocumento == null) {
            ctx.status(400).json(Map.of("error", "Falta el campo rutaDocumento"));
            return;
        }

        File doc = new File(rutaDocumento);
        if (!doc.exists()) {
            ctx.status(400).json(Map.of("error", "Documento no encontrado: " + rutaDocumento));
            return;
        }

        PdfSignatureVerifier.Resultado resultado = PdfSignatureVerifier.verificar(doc.toPath());

        List<Map<String, Object>> firmas = new ArrayList<>();
        for (PdfSignatureVerifier.Firma f : resultado.firmas()) {
            Map<String, Object> firma = new HashMap<>();
            firma.put("cedula",             f.titular().cedula());
            firma.put("firmante",           f.titular().nombre());
            firma.put("entidad",            f.entidad());
            firma.put("fecha",              f.fecha() != null ? sdf.format(f.fecha()) : "-");
            firma.put("estado",             f.valida() ? "valida" : "invalida");
            firma.put("razon",              f.razon());
            firma.put("aviso",              f.aviso());
            firma.put("integra",            f.integra());
            firma.put("certificadoEstado",  f.certificado().estado().name());
            firma.put("certificadoDetalle", f.certificado().detalle());
            firma.put("selloTiempo",        f.selloTiempo());
            firmas.add(firma);
        }

        ctx.json(Map.of(
            "firmas", firmas,
            "docValido", resultado.documentoValido(),
            "sinCambiosPosteriores", resultado.sinCambiosPosteriores()
        ));
    }
}
