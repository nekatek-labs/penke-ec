package com.nekateklabs.penke.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.api.BuildInfo;
import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.FirmaService;
import com.nekateklabs.penke.service.FirmaService.Credencial;
import com.nekateklabs.penke.service.FirmaService.Firma;
import com.nekateklabs.penke.service.FirmaService.FirmaException;
import com.nekateklabs.penke.service.FirmaService.Sello;
import com.nekateklabs.penke.service.VerificationRegistry;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * POST /firmar: firma PAdES con el motor de Penké (PDFBox + BouncyCastle).
 * El certificado se valida antes de firmar contra las entidades acreditadas
 * en Ecuador, con consulta de revocación por OCSP/CRL. La lógica vive en
 * {@link FirmaService}; esta ruta solo traduce entre JSON y el servicio.
 */
public class FirmarRoute implements Handler {

    private final ObjectMapper mapper = new ObjectMapper();
    private final FirmaService firmas;

    public FirmarRoute(VerificationRegistry verificaciones) {
        this.firmas = new FirmaService(verificaciones);
    }

    private static String str(Map<String, Object> body, String key, String def) {
        Object v = body.get(key);
        return v != null ? v.toString() : def;
    }

    private static double dec(Map<String, Object> body, String key, double def) {
        Object v = body.get(key);
        if (v instanceof Number n) return n.doubleValue();
        try { return v != null ? Double.parseDouble(v.toString()) : def; } catch (Exception e) { return def; }
    }

    private static int num(Map<String, Object> body, String key, int def) {
        Object v = body.get(key);
        if (v == null) return def;
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(v.toString()); } catch (Exception e) { return def; }
    }

    /** Lee "sellos" (varias firmas visibles) o, si no viene, los campos de un solo sello. */
    @SuppressWarnings("unchecked")
    static List<Sello> sellos(Map<String, Object> body) {
        List<Sello> out = new ArrayList<>();
        if (body.get("sellos") instanceof List<?> lista) {
            for (Object o : lista) {
                if (!(o instanceof Map<?, ?> m)) continue;
                Map<String, Object> s = (Map<String, Object>) m;
                out.add(new Sello(num(s, "pagina", 1), num(s, "stampLeft", 0), num(s, "stampBottom", 0),
                    StampGeometry.clampScale(dec(s, "stampScale", 1.0))));
            }
        }
        if (out.isEmpty()) {
            out.add(new Sello(num(body, "pagina", 1), num(body, "stampLeft", 0), num(body, "stampBottom", 0),
                StampGeometry.clampScale(dec(body, "stampScale", 1.0))));
        }
        return out;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void handle(Context ctx) throws Exception {
        Map<String, Object> body = mapper.readValue(ctx.body(), Map.class);
        try {
            ctx.json(firmar(body));
        } catch (FirmaException e) {
            Map<String, Object> error = new HashMap<>(e.extra());
            error.put("code", e.code());
            error.put("error", e.getMessage());
            ctx.status(e.status()).json(error);
        }
    }

    private Map<String, Object> firmar(Map<String, Object> body) throws Exception {
        String rutaDocumento  = str(body, "rutaDocumento", null);
        String rutaCert       = str(body, "rutaCertificado", null);
        String clave          = str(body, "clave", null);
        String tipoFirma      = str(body, "tipoFirma", "archivo");
        String requestedAlias = str(body, "alias", null);
        String estampado      = str(body, "estampado", null);
        String razonFirma     = str(body, "razonFirma", "");
        String localizacion   = str(body, "localizacion", "");
        // QR con URL de verificación (publica un registro con los datos del sello); si no, QR con texto
        boolean qrVerificable = Boolean.parseBoolean(str(body, "qrVerificable",
            String.valueOf("true".equalsIgnoreCase(System.getenv("PENKE_QR_VERIFICABLE")))));
        // Sellos en lower-left de coords PDF con su escala (1 = 170 × 56 pt); uno por firma
        List<Sello> sellos = sellos(body);
        boolean conSello   = estampado != null && !estampado.isBlank();

        // Aceptar tanto el campo nuevo como el viejo para compatibilidad con perfiles anteriores
        String carpetaBase = str(body, "carpetaBaseUsuario", null);
        if (carpetaBase == null) carpetaBase = str(body, "carpetaDestino", null);

        Path documento = rutaDocumento != null ? Path.of(rutaDocumento) : null;
        FirmaService.validarDocumento(documento, conSello, sellos);

        Credencial credencial = "token".equals(tipoFirma)
            ? FirmaService.token(requestedAlias, clave != null ? clave.toCharArray() : null)
            : FirmaService.archivo(rutaCert != null ? Path.of(rutaCert) : null, clave != null ? clave.toCharArray() : null);
        CertValidator.Resultado validacion = FirmaService.validarCertificado(credencial);
        FirmaService.validarSellos(documento, conSello, sellos);

        Firma firma = firmas.firmar(credencial, documento, conSello, sellos, razonFirma, localizacion, qrVerificable);

        // Carpeta base: la indicada por el usuario o Documentos del sistema
        Path base = carpetaBase != null && !carpetaBase.isBlank()
            ? Paths.get(carpetaBase)
            : Paths.get(System.getProperty("user.home"), "Documents");
        Path rutaSalida = FirmaService.guardar(firma.pdf(), documento, base);

        CertProfile perfil = CertProfile.from(credencial.cert());
        Map<String, Object> resp = new HashMap<>();
        resp.put("rutaFirmado",    rutaSalida.toString());
        resp.put("carpetaSalida",  rutaSalida.getParent().toString());
        resp.put("nombreFirmado",  rutaSalida.getFileName().toString());
        resp.put("firmante",       perfil.nombre());
        resp.put("cedula",         perfil.cedula());
        resp.put("backendBuildId", BuildInfo.BUILD_ID);
        if (validacion.estado() == CertValidator.Estado.REVOCACION_DESCONOCIDA) {
            resp.put("avisoCertificado", validacion.detalle());
        }
        if (firma.verificacionId() != null) {
            resp.put("verificacion", Map.of(
                "id",     firma.verificacionId(),
                "url",    firma.verificacionUrl(),
                "estado", firma.verificacionEstado().name().toLowerCase()
            ));
        }
        if (conSello) {
            // El motor dibuja cada sello exactamente en el rectángulo pedido
            List<Map<String, Object>> usados = new ArrayList<>();
            for (Sello s : sellos) {
                Map<String, Object> pu = new HashMap<>();
                pu.put("page",     s.pagina());
                pu.put("left",     s.left());
                pu.put("bottom",   s.bottom());
                pu.put("right",    s.left() + s.width());
                pu.put("top",      s.bottom() + s.height());
                pu.put("widthPt",  s.width());
                pu.put("heightPt", s.height());
                pu.put("scale",    s.scale());
                usados.add(pu);
            }
            resp.put("placementUsed", usados.get(0));
            resp.put("sellosUsados", usados);
            resp.put("firmas", usados.size());
        }
        return resp;
    }
}
