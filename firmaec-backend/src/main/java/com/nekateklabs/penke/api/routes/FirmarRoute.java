package com.nekateklabs.penke.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.api.BuildInfo;
import com.nekateklabs.penke.api.OutputPathResolver;
import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.CmsSignatureSigner;
import com.nekateklabs.penke.service.KeyStores;
import com.nekateklabs.penke.service.PenkeSigner;
import com.nekateklabs.penke.service.PenkeStampPainter;
import com.nekateklabs.penke.service.VerificationRegistry;
import io.javalin.http.Context;
import io.javalin.http.Handler;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.Map;

/**
 * POST /firmar: firma PAdES con el motor de Penké (PDFBox + BouncyCastle).
 * El certificado se valida antes de firmar contra las entidades acreditadas
 * en Ecuador, con consulta de revocación por OCSP/CRL.
 */
public class FirmarRoute implements Handler {

    private static final DateTimeFormatter FECHA_SELLO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'xxx");

    private final ObjectMapper mapper = new ObjectMapper();
    private final VerificationRegistry verificaciones;

    public FirmarRoute(VerificationRegistry verificaciones) {
        this.verificaciones = verificaciones;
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

    /** PDF firmado y, si el QR es verificable, el registro publicado para /v/&lt;id&gt;. */
    private record Firma(byte[] pdf, String verificacionId, String verificacionUrl,
                         VerificationRegistry.Estado verificacionEstado) {}

    private Firma firmar(
        KeyStore ks, String alias, char[] password, X509Certificate cert, Path documento, boolean conSello,
        int pagina, int stampLeft, int stampBottom, float stampW, float stampH,
        String razonFirma, String localizacion, boolean qrVerificable
    ) throws Exception {
        PrivateKey key = (PrivateKey) ks.getKey(alias, password);
        Certificate[] chain = ks.getCertificateChain(alias);
        if (chain == null || chain.length == 0) chain = new Certificate[]{ cert };
        CmsSignatureSigner cms = new CmsSignatureSigner(key, chain);

        CertProfile perfil = CertProfile.from(cert);
        ZonedDateTime ahora = ZonedDateTime.now();
        String fechaIso = ahora.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        // El id se decide antes de firmar porque la URL va dentro del sello firmado
        String id = conSello && qrVerificable ? VerificationRegistry.nuevoId() : null;
        PenkeSigner.StampPainter painter = conSello
            ? new PenkeStampPainter(perfil, ahora.format(FECHA_SELLO),
                id != null ? verificaciones.url(id) : PenkeStampPainter.qrTexto(perfil, fechaIso))
            : null;

        PenkeSigner.Request request = new PenkeSigner.Request(
            perfil.nombre(), razonFirma, localizacion, GregorianCalendar.from(ahora),
            pagina, stampLeft, stampBottom, stampW, stampH,
            painter
        );
        byte[] pdf = new PenkeSigner(cms).sign(documento, request);
        if (id == null) return new Firma(pdf, null, null, null);

        byte[] registro = VerificationRegistry.registro(id, pdf, fechaIso, perfil, cert.getSerialNumber().toString(16));
        byte[] firmaRegistro = cms.sign(new ByteArrayInputStream(registro));
        return new Firma(pdf, id, verificaciones.url(id), verificaciones.registrar(id, registro, firmaRegistro));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void handle(Context ctx) throws Exception {
        Map<String, Object> body = mapper.readValue(ctx.body(), Map.class);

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
        int    pagina      = num(body, "pagina", 1);
        // stampLeft/stampBottom: lower-left en coords PDF (el frontend siempre envía lower-left)
        int    stampLeft   = num(body, "stampLeft",   0);
        int    stampBottom = num(body, "stampBottom", 0);
        // Escala proporcional del sello elegida al posicionarlo (1 = 170 × 56 pt)
        double stampScale  = StampGeometry.clampScale(dec(body, "stampScale", 1.0));
        float  stampW      = StampGeometry.width(stampScale);
        float  stampH      = StampGeometry.height(stampScale);
        boolean conSello   = estampado != null && !estampado.isBlank();

        // Aceptar tanto el campo nuevo como el viejo para compatibilidad con perfiles anteriores
        String carpetaBase = str(body, "carpetaBaseUsuario", null);
        if (carpetaBase == null) carpetaBase = str(body, "carpetaDestino", null);

        if (rutaDocumento == null) {
            ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Falta campo obligatorio: rutaDocumento"));
            return;
        }
        File doc = new File(rutaDocumento);
        if (!doc.exists()) {
            ctx.status(400).json(Map.of(
                "code", "DOCUMENT_NOT_FOUND",
                "error", "Documento no encontrado: " + rutaDocumento,
                "path", rutaDocumento
            ));
            return;
        }

        KeyStore ks;
        String alias;
        if ("token".equals(tipoFirma)) {
            ks = KeyStores.windows();
            alias = (requestedAlias != null && !requestedAlias.isEmpty()) ? requestedAlias : KeyStores.aliasDeFirma(ks);
        } else {
            if (rutaCert == null) {
                ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "rutaCertificado es requerido para tipoFirma=archivo"));
                return;
            }
            if (clave == null) {
                ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Contraseña requerida"));
                return;
            }
            try {
                ks = KeyStores.pkcs12(Path.of(rutaCert), clave.toCharArray());
            } catch (KeyStores.ClaveIncorrecta e) {
                ctx.status(400).json(Map.of("code", "CERT_LOAD_FAILED", "error", "No se pudo cargar el certificado. Verifica la contraseña."));
                return;
            }
            alias = KeyStores.aliasDeFirma(ks);
        }
        X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
        if (cert == null) {
            ctx.status(400).json(Map.of("code", "CERT_LOAD_FAILED", "error", "No se encontró el certificado seleccionado"));
            return;
        }

        Certificate[] cadena = ks.getCertificateChain(alias);
        CertValidator.Resultado validacion = CertValidator.validar(
            cert, cadena != null ? Arrays.asList(cadena) : null, new Date(), true);
        if (!validacion.valido() && validacion.estado() != CertValidator.Estado.REVOCACION_DESCONOCIDA) {
            ctx.status(400).json(Map.of("code", "CERT_INVALID_" + validacion.estado().name(), "error", validacion.detalle()));
            return;
        }

        // Validar página y sello antes de firmar
        try (PDDocument pdfCheck = Loader.loadPDF(doc)) {
            int totalPages = pdfCheck.getNumberOfPages();
            if (conSello && (pagina < 1 || pagina > totalPages)) {
                ctx.status(400).json(Map.of(
                    "code",  "INVALID_PAGE",
                    "error", "Página " + pagina + " no existe en este documento (" + totalPages + " páginas)"
                ));
                return;
            }
            if (conSello) {
                // CropBox en coords internas PDF sin invertir por rotación, igual que convertToPdfPoint() de PDF.js
                PDRectangle box = pdfCheck.getPage(pagina - 1).getCropBox();
                float pageLeft = box.getLowerLeftX(), pageBottom = box.getLowerLeftY();
                float pageRight = box.getUpperRightX(), pageTop = box.getUpperRightY();
                boolean outOfBounds =
                    stampLeft                              < pageLeft   ||
                    stampLeft   + stampW                   > pageRight  ||
                    stampBottom                            < pageBottom ||
                    stampBottom + stampH                   > pageTop;
                if (outOfBounds) {
                    int sugLeft   = (int) Math.max(pageLeft,  Math.min(pageRight - stampW - StampGeometry.MARGIN_PT, stampLeft));
                    int sugBottom = (int) Math.max(pageBottom, Math.min(pageTop  - stampH - StampGeometry.MARGIN_PT, stampBottom));
                    ctx.status(400).json(Map.of(
                        "code",            "STAMP_OUT_OF_BOUNDS",
                        "error",           "La firma quedaría parcialmente fuera de la página.",
                        "suggestedLeft",   sugLeft,
                        "suggestedBottom", sugBottom
                    ));
                    return;
                }
            }
        }

        char[] password = (clave != null && !clave.isEmpty()) ? clave.toCharArray() : null;
        Firma firma = firmar(ks, alias, password, cert, doc.toPath(), conSello,
            pagina, stampLeft, stampBottom, stampW, stampH, razonFirma, localizacion, qrVerificable);
        byte[] firmado = firma.pdf();

        // Carpeta base: la indicada por el usuario o Documentos del sistema
        Path base = carpetaBase != null && !carpetaBase.isBlank()
            ? Paths.get(carpetaBase)
            : Paths.get(System.getProperty("user.home"), "Documents");

        if (Files.exists(base) && !Files.isWritable(base)) {
            ctx.status(500).json(Map.of(
                "code", "OUTPUT_DIRECTORY_NOT_WRITABLE",
                "error", "No se puede escribir en la carpeta seleccionada.",
                "path", base.toString()
            ));
            return;
        }

        Path rutaSalida;
        try {
            rutaSalida = OutputPathResolver.resolve(doc.toPath(), base);
        } catch (Exception e) {
            ctx.status(500).json(Map.of(
                "code", "OUTPUT_DIRECTORY_CREATE_FAILED",
                "error", "No se pudo crear la carpeta de destino: " + e.getMessage(),
                "path", base.toString()
            ));
            return;
        }

        // Escritura segura: guardar en temporal y mover atómicamente
        Path temporal = rutaSalida.getParent().resolve(rutaSalida.getFileName() + ".tmp");
        try {
            Files.write(temporal, firmado);
            try {
                Files.move(temporal, rutaSalida, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temporal, rutaSalida, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            try { Files.deleteIfExists(temporal); } catch (Exception ignored) {}
            ctx.status(500).json(Map.of(
                "code", "OUTPUT_WRITE_FAILED",
                "error", "Error al escribir el archivo firmado: " + e.getMessage(),
                "path", rutaSalida.toString()
            ));
            return;
        }

        if (!Files.isRegularFile(rutaSalida) || Files.size(rutaSalida) == 0) {
            ctx.status(500).json(Map.of("code", "OUTPUT_WRITE_FAILED", "error", "El archivo firmado quedó vacío o no se creó correctamente."));
            return;
        }

        CertProfile perfil = CertProfile.from(cert);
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
            // El motor dibuja el sello exactamente en el rectángulo pedido
            Map<String, Object> pu = new HashMap<>();
            pu.put("page",     pagina);
            pu.put("left",     stampLeft);
            pu.put("bottom",   stampBottom);
            pu.put("right",    stampLeft + stampW);
            pu.put("top",      stampBottom + stampH);
            pu.put("widthPt",  stampW);
            pu.put("heightPt", stampH);
            pu.put("scale",    stampScale);
            resp.put("placementUsed", pu);
        }

        ctx.json(resp);
    }
}
