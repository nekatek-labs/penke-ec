package ec.gob.firmadigital.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import ec.gob.firmadigital.api.BuildInfo;
import ec.gob.firmadigital.api.OutputPathResolver;
import ec.gob.firmadigital.api.SigningEngine;
import ec.gob.firmadigital.api.StampGeometry;
import ec.gob.firmadigital.cliente.FirmaDigital;
import ec.gob.firmadigital.libreria.certificate.CertEcUtils;
import ec.gob.firmadigital.libreria.certificate.CertUtils;
import ec.gob.firmadigital.libreria.certificate.to.DatosUsuario;
import ec.gob.firmadigital.libreria.keystore.FileKeyStoreProvider;
import ec.gob.firmadigital.libreria.utils.X509CertificateUtils;
import ec.gob.firmadigital.service.CertProfile;
import ec.gob.firmadigital.service.CmsSignatureSigner;
import ec.gob.firmadigital.service.PenkeSigner;
import ec.gob.firmadigital.service.PenkeStampPainter;
import ec.gob.firmadigital.service.VerificationRegistry;
import ec.gob.firmadigital.utils.PropertiesUtils;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import com.itextpdf.forms.PdfAcroForm;
import com.itextpdf.forms.fields.PdfFormField;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.pdf.PdfArray;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfName;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.PdfCanvas;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.io.font.constants.StandardFonts;
import com.itextpdf.kernel.colors.ColorConstants;

import java.awt.Point;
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
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class FirmarRoute implements Handler {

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

    /**
     * Agrega la procedencia de Penke antes de firmar criptográficamente.
     * Nunca se modifica el PDF después de la firma: la leyenda queda incluida
     * en el contenido que protege la firma PAdES.
     */
    private static Path prepararDocumentoConMarcaPenke(
        Path origen, int pagina, int stampLeft, int stampBottom
    ) throws Exception {
        Path temporal = Files.createTempFile("penke-sello-", ".pdf");
        try (PdfDocument pdf = new PdfDocument(
                new PdfReader(origen.toString()),
                new com.itextpdf.kernel.pdf.PdfWriter(temporal.toString()))) {
            PdfPage page = pdf.getPage(pagina);
            Rectangle box = page.getCropBox();
            if (box == null) box = page.getMediaBox();

            PdfFont font = PdfFontFactory.createFont(StandardFonts.HELVETICA);
            float centerX = stampLeft + StampGeometry.WIDTH_PT / 2f;
            float baseline = stampBottom - 9f;
            if (baseline < box.getBottom() + 7f) {
                baseline = stampBottom + StampGeometry.HEIGHT_PT + 9f;
            }

            String label = "Firmado mediante Penke";
            float labelWidth = font.getWidth(label, 7f);
            PdfCanvas canvas = new PdfCanvas(page);
            canvas.beginText()
                .setFontAndSize(font, 7f)
                .setFillColor(ColorConstants.DARK_GRAY)
                .moveText(centerX - labelWidth / 2f, baseline)
                .showText(label)
                .endText();
        } catch (Exception e) {
            try { Files.deleteIfExists(temporal); } catch (Exception ignored) {}
            throw e;
        }
        return temporal;
    }

    private static byte[] firmarConFirmaEc(
        KeyStore ks, String alias, char[] password, Path documento, String estampado,
        int pagina, int stampLeft, int stampBottom, String razonFirma, String localizacion
    ) throws Exception {
        // FirmaEC interpreta Point(x, y) como (left, top) del sello en coords PDF.
        // El frontend siempre envía stampLeft/stampBottom (lower-left); convertimos aquí.
        int firmaEcX = stampLeft;
        int firmaEcY = stampBottom + StampGeometry.HEIGHT_PT;  // bottom → top (UPPER_LEFT anchor)

        Path documentoParaFirmar = documento;
        Path marcaTemporal = null;
        try {
            if (estampado != null && !estampado.isBlank()) {
                marcaTemporal = prepararDocumentoConMarcaPenke(
                    documentoParaFirmar, pagina, stampLeft, stampBottom
                );
                documentoParaFirmar = marcaTemporal;
            }
            return FirmaDigital.firmar(
                ks, alias, documentoParaFirmar.toFile(),
                password,
                new Point(firmaEcX, firmaEcY),
                pagina,
                razonFirma,
                localizacion,
                estampado
            );
        } finally {
            if (marcaTemporal != null) {
                try { Files.deleteIfExists(marcaTemporal); } catch (Exception ignored) {}
            }
        }
    }

    /** PDF firmado y, si el QR es verificable, el registro publicado para /v/&lt;id&gt;. */
    private record FirmaPenke(byte[] pdf, String verificacionId, String verificacionUrl,
                              VerificationRegistry.Estado verificacionEstado) {}

    /** Motor propio (PDFBox): la procedencia Penké va dentro del sello. */
    private FirmaPenke firmarConPenke(
        KeyStore ks, String alias, char[] password, X509Certificate cert, Path documento, String estampado,
        int pagina, int stampLeft, int stampBottom, String razonFirma, String localizacion, boolean qrVerificable
    ) throws Exception {
        PrivateKey key = (PrivateKey) ks.getKey(alias, password);
        Certificate[] chain = ks.getCertificateChain(alias);
        if (chain == null || chain.length == 0) chain = new Certificate[]{ cert };
        CmsSignatureSigner cms = new CmsSignatureSigner(key, chain);

        CertProfile perfil = CertProfile.from(cert);
        ZonedDateTime ahora = ZonedDateTime.now();
        String fechaIso = ahora.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        boolean conSello = estampado != null && !estampado.isBlank();
        // El id se decide antes de firmar porque la URL va dentro del sello firmado
        String id = conSello && qrVerificable ? VerificationRegistry.nuevoId() : null;
        PenkeSigner.StampPainter painter = conSello
            ? new PenkeStampPainter(perfil, ahora.format(FECHA_SELLO),
                id != null ? verificaciones.url(id) : PenkeStampPainter.qrTexto(perfil, fechaIso))
            : null;

        PenkeSigner.Request request = new PenkeSigner.Request(
            perfil.nombre(), razonFirma, localizacion, GregorianCalendar.from(ahora),
            pagina, stampLeft, stampBottom, SigningEngine.PENKE.widthPt, SigningEngine.PENKE.heightPt,
            painter
        );
        byte[] pdf = new PenkeSigner(cms).sign(documento, request);
        if (id == null) return new FirmaPenke(pdf, null, null, null);

        byte[] registro = VerificationRegistry.registro(id, pdf, fechaIso, perfil, cert.getSerialNumber().toString(16));
        byte[] firmaRegistro = cms.sign(new ByteArrayInputStream(registro));
        return new FirmaPenke(pdf, id, verificaciones.url(id), verificaciones.registrar(id, registro, firmaRegistro));
    }

    private final VerificationRegistry verificaciones;

    public FirmarRoute(VerificationRegistry verificaciones) {
        this.verificaciones = verificaciones;
    }

    private static final DateTimeFormatter FECHA_SELLO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'xxx");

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
        // Motor de firma: "firmaec" (librería oficial, por defecto) o "penke" (PDFBox, en pruebas)
        String motorId        = str(body, "motor", null);
        SigningEngine motor   = SigningEngine.fromId(motorId);
        // QR con URL de verificación (publica un registro con los datos del sello); si no, QR con texto
        boolean qrVerificable = Boolean.parseBoolean(str(body, "qrVerificable",
            String.valueOf("true".equalsIgnoreCase(System.getenv("PENKE_QR_VERIFICABLE")))));
        int    pagina      = num(body, "pagina", 1);
        // stampLeft/stampBottom: lower-left en coords PDF (fronted siempre envía lower-left)
        int    stampLeft   = num(body, "stampLeft",   0);
        int    stampBottom = num(body, "stampBottom", 0);

        // Aceptar tanto el campo nuevo como el viejo para compatibilidad con perfiles anteriores
        String carpetaBase = str(body, "carpetaBaseUsuario", null);
        if (carpetaBase == null) carpetaBase = str(body, "carpetaDestino", null);

        if (rutaDocumento == null) {
            ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Falta campo obligatorio: rutaDocumento"));
            return;
        }
        if (motor == null) {
            ctx.status(400).json(Map.of("code", "INVALID_ENGINE", "error", "Motor de firma desconocido: " + motorId));
            return;
        }

        KeyStore ks;
        String alias;
        if ("token".equals(tipoFirma)) {
            KeyStore windowsKs = KeyStore.getInstance("Windows-MY");
            windowsKs.load(null, null);
            ks = windowsKs;
            alias = (requestedAlias != null && !requestedAlias.isEmpty())
                ? requestedAlias : CertUtils.seleccionarAlias(ks, null);
        } else {
            if (rutaCert == null) {
                ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "rutaCertificado es requerido para tipoFirma=archivo"));
                return;
            }
            if (clave == null) {
                ctx.status(400).json(Map.of("code", "MISSING_FIELD", "error", "Contraseña requerida"));
                return;
            }
            FileKeyStoreProvider ksp = new FileKeyStoreProvider(rutaCert);
            ks = ksp.getKeystore(clave.toCharArray());
            alias = CertUtils.seleccionarAlias(ks, null);
        }

        if (ks == null) {
            ctx.status(400).json(Map.of("code", "CERT_LOAD_FAILED", "error", "No se pudo cargar el certificado. Verifica la contraseña."));
            return;
        }
        X509Certificate cert = CertUtils.getCert(ks, alias);

        // Validar certificado contra OCSP de MINTEL
        X509CertificateUtils validator = new X509CertificateUtils();
        validator.validarX509Certificate(cert, null, PropertiesUtils.versionBase64());

        // Recoger nombres de campos Sig existentes ANTES de firmar para identificar el campo nuevo
        Set<String> preExistingSigFields = new HashSet<>();
        try (PdfDocument originalPdf = new PdfDocument(new PdfReader(rutaDocumento))) {
            PdfAcroForm preForm = PdfAcroForm.getAcroForm(originalPdf, false);
            if (preForm != null) {
                for (Map.Entry<String, PdfFormField> e : preForm.getAllFormFields().entrySet()) {
                    if (PdfName.Sig.equals(e.getValue().getFormType()))
                        preExistingSigFields.add(e.getKey());
                }
            }
        } catch (Exception ignored) {}

        File doc = new File(rutaDocumento);
        if (!doc.exists()) {
            ctx.status(400).json(Map.of(
                "code", "DOCUMENT_NOT_FOUND",
                "error", "Documento no encontrado: " + rutaDocumento,
                "path", rutaDocumento
            ));
            return;
        }

        // Validar página y sello antes de firmar
        if (estampado != null && !estampado.isBlank()) {
            try (PdfDocument pdfCheck = new PdfDocument(new PdfReader(rutaDocumento))) {
                int totalPages = pdfCheck.getNumberOfPages();

                // Rechazar página inválida — no clampar y firmar en otra página
                if (pagina < 1 || pagina > totalPages) {
                    ctx.status(400).json(Map.of(
                        "code",  "INVALID_PAGE",
                        "error", "Página " + pagina + " no existe en este documento (" + totalPages + " páginas)"
                    ));
                    return;
                }

                // Usar CropBox (o MediaBox) en coords internas PDF sin invertir por rotación.
                // convertToPdfPoint() de PDF.js también devuelve coords internas sin rotación.
                PdfPage   pdfPage = pdfCheck.getPage(pagina);
                Rectangle box     = pdfPage.getCropBox();
                if (box == null) box = pdfPage.getMediaBox();
                float pageLeft   = box.getLeft();
                float pageBottom = box.getBottom();
                float pageRight  = box.getRight();
                float pageTop    = box.getTop();

                boolean outOfBounds =
                    stampLeft                      < pageLeft   ||
                    stampLeft   + motor.widthPt    > pageRight  ||
                    stampBottom                    < pageBottom ||
                    stampBottom + motor.heightPt   > pageTop;

                if (outOfBounds) {
                    int sugLeft   = (int) Math.max(pageLeft,  Math.min(pageRight  - motor.widthPt  - StampGeometry.MARGIN_PT, stampLeft));
                    int sugBottom = (int) Math.max(pageBottom, Math.min(pageTop   - motor.heightPt - StampGeometry.MARGIN_PT, stampBottom));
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
        FirmaPenke firmaPenke = motor == SigningEngine.PENKE
            ? firmarConPenke(ks, alias, password, cert, doc.toPath(), estampado,
                pagina, stampLeft, stampBottom, razonFirma, localizacion, qrVerificable)
            : null;
        byte[] firmado = firmaPenke != null
            ? firmaPenke.pdf()
            : firmarConFirmaEc(ks, alias, password, doc.toPath(), estampado,
                pagina, stampLeft, stampBottom, razonFirma, localizacion);

        if (firmado == null || firmado.length == 0) {
            ctx.status(500).json(Map.of("code", "SIGNED_BYTES_EMPTY", "error", "FirmaDigital.firmar() retornó vacío. Verifica el certificado y el PDF."));
            return;
        }

        // Carpeta base: la indicada por el usuario o Documentos del sistema
        Path base;
        if (carpetaBase != null && !carpetaBase.isBlank()) {
            base = Paths.get(carpetaBase);
        } else {
            base = Paths.get(System.getProperty("user.home"), "Documents");
        }

        // Verificar permisos de escritura en la carpeta base
        if (Files.exists(base) && !Files.isWritable(base)) {
            ctx.status(500).json(Map.of(
                "code", "OUTPUT_DIRECTORY_NOT_WRITABLE",
                "error", "No se puede escribir en la carpeta seleccionada.",
                "path", base.toString()
            ));
            return;
        }

        // Resolver ruta de salida usando OutputPathResolver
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

        // Verificación posterior
        if (!Files.exists(rutaSalida) || !Files.isRegularFile(rutaSalida) || Files.size(rutaSalida) == 0) {
            ctx.status(500).json(Map.of("code", "OUTPUT_WRITE_FAILED", "error", "El archivo firmado quedó vacío o no se creó correctamente."));
            return;
        }

        DatosUsuario datos = CertEcUtils.getDatosUsuarios(cert);
        Map<String, Object> resp = new HashMap<>();
        resp.put("rutaFirmado",    rutaSalida.toString());
        resp.put("carpetaSalida",  rutaSalida.getParent().toString());
        resp.put("nombreFirmado",  rutaSalida.getFileName().toString());
        resp.put("firmante",       datos != null ? datos.getNombre() + " " + datos.getApellido() : alias);
        resp.put("cedula",         datos != null ? datos.getCedula() : "");
        resp.put("backendBuildId", BuildInfo.BUILD_ID);
        resp.put("motor",          motor.id);
        if (firmaPenke != null && firmaPenke.verificacionId() != null) {
            resp.put("verificacion", Map.of(
                "id",     firmaPenke.verificacionId(),
                "url",    firmaPenke.verificacionUrl(),
                "estado", firmaPenke.verificacionEstado().name().toLowerCase()
            ));
        }

        // Leer el /Rect real del campo de firma que acaba de crearse en el PDF
        if (estampado != null && !estampado.isBlank()) {
            Map<String, Object> pu = new HashMap<>();
            pu.put("page",      pagina);
            pu.put("left",      stampLeft);   // lower-left solicitado (fallback si no se encuentra el campo)
            pu.put("bottom",    stampBottom);
            pu.put("widthPt",   motor.widthPt);
            pu.put("heightPt",  motor.heightPt);
            try (PdfDocument signedPdf = new PdfDocument(new PdfReader(rutaSalida.toString()))) {
                PdfAcroForm form = PdfAcroForm.getAcroForm(signedPdf, false);
                if (form != null) {
                    for (Map.Entry<String, PdfFormField> entry : form.getAllFormFields().entrySet()) {
                        PdfFormField field = entry.getValue();
                        if (!PdfName.Sig.equals(field.getFormType())) continue;
                        // Saltar campos que ya existían antes de firmar
                        if (preExistingSigFields.contains(entry.getKey())) continue;
                        PdfArray rect = field.getPdfObject().getAsArray(PdfName.Rect);
                        if (rect == null && !field.getWidgets().isEmpty())
                            rect = field.getWidgets().get(0).getRectangle();
                        if (rect == null || rect.size() < 4) continue;
                        float ax1 = rect.getAsNumber(0).floatValue();
                        float ay1 = rect.getAsNumber(1).floatValue();
                        float ax2 = rect.getAsNumber(2).floatValue();
                        float ay2 = rect.getAsNumber(3).floatValue();
                        float aLeft   = Math.min(ax1, ax2);
                        float aBottom = Math.min(ay1, ay2);
                        float aRight  = Math.max(ax1, ax2);
                        float aTop    = Math.max(ay1, ay2);
                        pu.put("left",      aLeft);
                        pu.put("bottom",    aBottom);
                        pu.put("right",     aRight);
                        pu.put("top",       aTop);
                        pu.put("widthPt",   aRight  - aLeft);
                        pu.put("heightPt",  aTop    - aBottom);
                        break; // Solo el primer campo nuevo (el que acabamos de crear)
                    }
                }
            } catch (Exception ignored) {}
            resp.put("placementUsed", pu);
        }

        ctx.json(resp);
    }
}
