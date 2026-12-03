package com.nekateklabs.penke.service;

import com.nekateklabs.penke.api.OutputPathResolver;
import com.nekateklabs.penke.api.StampGeometry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.ByteArrayInputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import java.util.List;
import java.util.Map;

/**
 * Firma de documentos con el motor de Penké, sin depender de HTTP: la usan la
 * ruta POST /firmar de la app y el servidor MCP. Cada paso que puede fallar
 * lanza {@link FirmaException} con un código estable para el cliente.
 */
public class FirmaService {

    private static final DateTimeFormatter FECHA_SELLO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'xxx");

    /** Máximo de sellos por documento: cada uno es una firma incremental completa. */
    public static final int MAX_SELLOS = 50;

    /** Un sello visible: página, esquina inferior izquierda en puntos PDF y escala. */
    public record Sello(int pagina, int left, int bottom, double scale) {
        public float width()  { return StampGeometry.width(scale); }
        public float height() { return StampGeometry.height(scale); }
    }

    /** Certificado listo para firmar: almacén, alias y certificado del titular. */
    public record Credencial(KeyStore ks, String alias, X509Certificate cert, char[] password) {}

    /** PDF firmado y, si el QR es verificable, el registro publicado para /v/&lt;id&gt;. */
    public record Firma(byte[] pdf, String verificacionId, String verificacionUrl,
                        VerificationRegistry.Estado verificacionEstado) {}

    /** Error de firma con código estable, estado HTTP sugerido y datos extra para el cliente. */
    public static class FirmaException extends Exception {
        private final String code;
        private final int status;
        private final Map<String, Object> extra;

        public FirmaException(String code, String mensaje) { this(code, mensaje, 400, Map.of()); }

        public FirmaException(String code, String mensaje, int status, Map<String, Object> extra) {
            super(mensaje);
            this.code = code;
            this.status = status;
            this.extra = extra;
        }

        public String code() { return code; }
        public int status() { return status; }
        public Map<String, Object> extra() { return extra; }
    }

    private final VerificationRegistry verificaciones;

    public FirmaService(VerificationRegistry verificaciones) {
        this.verificaciones = verificaciones;
    }

    /** Certificado de un archivo .p12/.pfx. */
    public static Credencial archivo(Path p12, char[] clave) throws Exception {
        if (p12 == null) throw new FirmaException("MISSING_FIELD", "rutaCertificado es requerido para tipoFirma=archivo");
        if (clave == null) throw new FirmaException("MISSING_FIELD", "Contraseña requerida");
        KeyStore ks;
        try {
            ks = KeyStores.pkcs12(p12, clave);
        } catch (KeyStores.ClaveIncorrecta e) {
            throw new FirmaException("CERT_LOAD_FAILED", "No se pudo cargar el certificado. Verifica la contraseña.");
        }
        return credencial(ks, KeyStores.aliasDeFirma(ks), clave.length > 0 ? clave : null);
    }

    /** Certificado de un token USB del almacén de Windows; el PIN lo pide el sistema. */
    public static Credencial token(String alias, char[] pin) throws Exception {
        KeyStore ks = KeyStores.windows();
        String a = alias != null && !alias.isEmpty() ? alias : KeyStores.aliasDeFirma(ks);
        return credencial(ks, a, pin != null && pin.length > 0 ? pin : null);
    }

    private static Credencial credencial(KeyStore ks, String alias, char[] password) throws Exception {
        X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
        if (cert == null) throw new FirmaException("CERT_LOAD_FAILED", "No se encontró el certificado seleccionado");
        return new Credencial(ks, alias, cert, password);
    }

    /**
     * Valida el certificado contra las entidades acreditadas, con revocación.
     * Si no se pudo saber el estado de revocación, se permite firmar y el
     * resultado lo indica para avisar a la persona.
     */
    public static CertValidator.Resultado validarCertificado(Credencial c) throws Exception {
        Certificate[] cadena = c.ks().getCertificateChain(c.alias());
        CertValidator.Resultado r = CertValidator.validar(
            c.cert(), cadena != null ? Arrays.asList(cadena) : null, new Date(), true);
        if (!r.valido() && r.estado() != CertValidator.Estado.REVOCACION_DESCONOCIDA) {
            throw new FirmaException("CERT_INVALID_" + r.estado().name(), r.detalle());
        }
        return r;
    }

    /** Comprueba la cantidad de sellos y que el documento exista. */
    public static void validarDocumento(Path documento, boolean conSello, List<Sello> sellos) throws FirmaException {
        if (conSello && sellos.size() > MAX_SELLOS) {
            throw new FirmaException("TOO_MANY_STAMPS", "Se pueden poner hasta " + MAX_SELLOS + " firmas en un documento.");
        }
        if (documento == null) throw new FirmaException("MISSING_FIELD", "Falta campo obligatorio: rutaDocumento");
        if (!Files.exists(documento)) {
            throw new FirmaException("DOCUMENT_NOT_FOUND", "Documento no encontrado: " + documento, 400,
                Map.of("path", documento.toString()));
        }
    }

    /** Comprueba que cada sello caiga en una página existente y dentro de ella. */
    public static void validarSellos(Path documento, boolean conSello, List<Sello> sellos) throws Exception {
        try (PDDocument pdf = Loader.loadPDF(documento.toFile())) {
            int totalPages = pdf.getNumberOfPages();
            for (Sello s : conSello ? sellos : List.<Sello>of()) {
                if (s.pagina() < 1 || s.pagina() > totalPages) {
                    throw new FirmaException("INVALID_PAGE",
                        "Página " + s.pagina() + " no existe en este documento (" + totalPages + " páginas)");
                }
                // CropBox en coords internas PDF sin invertir por rotación, igual que convertToPdfPoint() de PDF.js
                PDRectangle box = pdf.getPage(s.pagina() - 1).getCropBox();
                float pageLeft = box.getLowerLeftX(), pageBottom = box.getLowerLeftY();
                float pageRight = box.getUpperRightX(), pageTop = box.getUpperRightY();
                float w = s.width(), h = s.height();
                boolean fuera = s.left() < pageLeft || s.left() + w > pageRight
                    || s.bottom() < pageBottom || s.bottom() + h > pageTop;
                if (fuera) {
                    int sugLeft   = (int) Math.max(pageLeft,  Math.min(pageRight - w - StampGeometry.MARGIN_PT, s.left()));
                    int sugBottom = (int) Math.max(pageBottom, Math.min(pageTop  - h - StampGeometry.MARGIN_PT, s.bottom()));
                    throw new FirmaException("STAMP_OUT_OF_BOUNDS",
                        "La firma de la página " + s.pagina() + " quedaría parcialmente fuera de la página.", 400,
                        Map.of("suggestedLeft", sugLeft, "suggestedBottom", sugBottom));
                }
            }
        }
    }

    /**
     * Firma el documento una vez por sello, de forma incremental: cada sello es una
     * firma PAdES completa del mismo titular. Todas comparten la fecha y, si el QR
     * es verificable, un solo registro calculado sobre el PDF final.
     */
    public Firma firmar(Credencial c, Path documento, boolean conSello, List<Sello> sellos,
                        String razonFirma, String localizacion, boolean qrVerificable) throws Exception {
        PrivateKey key = (PrivateKey) c.ks().getKey(c.alias(), c.password());
        Certificate[] chain = c.ks().getCertificateChain(c.alias());
        if (chain == null || chain.length == 0) chain = new Certificate[]{ c.cert() };
        CmsSignatureSigner cms = new CmsSignatureSigner(key, chain);

        CertProfile perfil = CertProfile.from(c.cert());
        ZonedDateTime ahora = ZonedDateTime.now();
        String fechaIso = ahora.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        // El id se decide antes de firmar porque la URL va dentro del sello firmado
        String id = conSello && qrVerificable ? VerificationRegistry.nuevoId() : null;
        PenkeSigner.StampPainter painter = conSello
            ? new PenkeStampPainter(perfil, ahora.format(FECHA_SELLO),
                id != null ? verificaciones.url(id) : PenkeStampPainter.qrTexto(perfil, fechaIso))
            : null;

        PenkeSigner signer = new PenkeSigner(cms);
        byte[] pdf = Files.readAllBytes(documento);
        // Sin sello visible se firma una sola vez
        for (Sello s : conSello ? sellos : sellos.subList(0, 1)) {
            PenkeSigner.Request request = new PenkeSigner.Request(
                perfil.nombre(), razonFirma, localizacion, GregorianCalendar.from(ahora),
                s.pagina(), s.left(), s.bottom(), s.width(), s.height(),
                painter
            );
            pdf = signer.sign(pdf, request);
        }
        if (id == null) return new Firma(pdf, null, null, null);

        byte[] registro = VerificationRegistry.registro(id, pdf, fechaIso, perfil, c.cert().getSerialNumber().toString(16));
        byte[] firmaRegistro = cms.sign(new ByteArrayInputStream(registro));
        return new Firma(pdf, id, verificaciones.url(id), verificaciones.registrar(id, registro, firmaRegistro));
    }

    /**
     * Guarda el PDF firmado en base/"Penké Firmas"/{nombre}_penke.pdf sin pisar
     * nada: escribe a un temporal y lo mueve de forma atómica.
     */
    public static Path guardar(byte[] firmado, Path original, Path base) throws Exception {
        if (Files.exists(base) && !Files.isWritable(base)) {
            throw new FirmaException("OUTPUT_DIRECTORY_NOT_WRITABLE", "No se puede escribir en la carpeta seleccionada.",
                500, Map.of("path", base.toString()));
        }
        Path salida;
        try {
            salida = OutputPathResolver.resolve(original, base);
        } catch (Exception e) {
            throw new FirmaException("OUTPUT_DIRECTORY_CREATE_FAILED",
                "No se pudo crear la carpeta de destino: " + e.getMessage(), 500, Map.of("path", base.toString()));
        }

        Path temporal = salida.getParent().resolve(salida.getFileName() + ".tmp");
        try {
            Files.write(temporal, firmado);
            try {
                Files.move(temporal, salida, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporal, salida, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            try { Files.deleteIfExists(temporal); } catch (Exception ignored) {}
            throw new FirmaException("OUTPUT_WRITE_FAILED", "Error al escribir el archivo firmado: " + e.getMessage(),
                500, Map.of("path", salida.toString()));
        }

        if (!Files.isRegularFile(salida) || Files.size(salida) == 0) {
            throw new FirmaException("OUTPUT_WRITE_FAILED", "El archivo firmado quedó vacío o no se creó correctamente.",
                500, Map.of());
        }
        return salida;
    }
}
