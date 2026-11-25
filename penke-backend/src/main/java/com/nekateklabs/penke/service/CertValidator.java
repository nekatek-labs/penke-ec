package com.nekateklabs.penke.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertPath;
import java.security.cert.CertPathBuilder;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidator;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.CertificateRevokedException;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.PKIXCertPathBuilderResult;
import java.security.cert.PKIXParameters;
import java.security.cert.PKIXReason;
import java.security.cert.PKIXRevocationChecker;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validación de certificados de firma contra las entidades de certificación
 * acreditadas en Ecuador (src/main/resources/ca): cadena de confianza,
 * vigencia y revocación por OCSP, con la CRL como respaldo.
 */
public final class CertValidator {

    public enum Estado {
        VALIDO, CADUCADO, NO_VIGENTE, REVOCADO, NO_CONFIABLE,
        /** Cadena y vigencia correctas, pero no se pudo consultar OCSP ni CRL. */
        REVOCACION_DESCONOCIDA
    }

    public record Resultado(Estado estado, String detalle, Date revocadoEn) {
        public boolean valido() {
            return estado == Estado.VALIDO;
        }
    }

    static final Set<TrustAnchor> RAICES;
    static final List<X509Certificate> INTERMEDIAS;

    static {
        // OCSP está activo por defecto en PKIXRevocationChecker; la descarga de CRL no.
        System.setProperty("com.sun.security.enableCRLDP", "true");
        System.setProperty("com.sun.security.ocsp.timeout", "8");
        System.setProperty("com.sun.security.crl.timeout", "8");
        // Las subordinadas conocidas también son anclas: algunas entidades emiten
        // bajo raíces nuevas que no siempre están publicadas (p. ej. la SubCA-2 de
        // Security Data cuelga de "RAIZ CA-2", ausente del listado de FirmaEC).
        INTERMEDIAS = cargarPem("/ca/ec-intermediates.pem");
        Set<TrustAnchor> raices = new HashSet<>();
        for (X509Certificate c : cargarPem("/ca/ec-roots.pem")) raices.add(new TrustAnchor(c, null));
        for (X509Certificate c : INTERMEDIAS) raices.add(new TrustAnchor(c, null));
        RAICES = Set.copyOf(raices);
    }

    private CertValidator() {}

    /**
     * @param cert       certificado a validar
     * @param cadena     certificados adicionales (p. ej. los del .p12 o del CMS)
     * @param fecha      momento para el que se valida (ahora al firmar; la fecha de firma al verificar)
     * @param revocacion true para consultar OCSP/CRL
     */
    public static Resultado validar(X509Certificate cert, Collection<? extends Certificate> cadena,
                                    Date fecha, boolean revocacion) {
        return validar(cert, cadena, fecha, revocacion, RAICES);
    }

    /**
     * Con anclas adicionales a las de Ecuador (Penké Web en pruebas locales, con
     * la variable PENKE_WEB_CA_PRUEBA). En producción {@code extra} va vacío.
     */
    public static Resultado validar(X509Certificate cert, Collection<? extends Certificate> cadena,
                                    Date fecha, boolean revocacion, Collection<X509Certificate> extra) {
        if (extra == null || extra.isEmpty()) return validar(cert, cadena, fecha, revocacion);
        Set<TrustAnchor> anclas = new HashSet<>(RAICES);
        for (X509Certificate c : extra) anclas.add(new TrustAnchor(c, null));
        return validar(cert, cadena, fecha, revocacion, anclas);
    }

    /** Igual que {@link #validar(X509Certificate, Collection, Date, boolean)} con otras anclas (pruebas). */
    static Resultado validar(X509Certificate cert, Collection<? extends Certificate> cadena,
                             Date fecha, boolean revocacion, Set<TrustAnchor> anclas) {
        try {
            cert.checkValidity(fecha);
        } catch (CertificateExpiredException e) {
            return new Resultado(Estado.CADUCADO, "El certificado estaba caducado en esa fecha", null);
        } catch (CertificateNotYetValidException e) {
            return new Resultado(Estado.NO_VIGENTE, "El certificado aún no era válido en esa fecha", null);
        }

        CertPath path;
        try {
            path = construirCadena(cert, cadena, fecha, anclas);
        } catch (CertPathBuilderException e) {
            return new Resultado(Estado.NO_CONFIABLE,
                "El certificado no fue emitido por una entidad de certificación acreditada en Ecuador", null);
        } catch (Exception e) {
            return new Resultado(Estado.NO_CONFIABLE, "No se pudo validar la cadena del certificado: " + e.getMessage(), null);
        }
        if (!revocacion) return new Resultado(Estado.VALIDO, "Cadena de confianza válida", null);

        // El estado de revocación se consulta al día de hoy. Si el certificado ya
        // caducó, la entidad ya no publica su estado: se acepta la validez a la fecha dada.
        Date ahora = new Date();
        if (ahora.after(cert.getNotAfter())) {
            return new Resultado(Estado.VALIDO, "Cadena válida; certificado caducado después de la fecha evaluada", null);
        }
        return consultarRevocacion(path, anclas);
    }

    static CertPath construirCadena(X509Certificate cert, Collection<? extends Certificate> cadena, Date fecha,
                                    Set<TrustAnchor> anclas) throws Exception {
        X509CertSelector objetivo = new X509CertSelector();
        objetivo.setCertificate(cert);
        PKIXBuilderParameters params = new PKIXBuilderParameters(anclas, objetivo);
        List<Certificate> conocidos = new ArrayList<>(INTERMEDIAS);
        if (cadena != null) conocidos.addAll(cadena);
        conocidos.add(cert);
        params.addCertStore(CertStore.getInstance("Collection", new CollectionCertStoreParameters(conocidos)));
        params.setDate(fecha);
        params.setRevocationEnabled(false);
        return ((PKIXCertPathBuilderResult) CertPathBuilder.getInstance("PKIX").build(params)).getCertPath();
    }

    static Resultado consultarRevocacion(CertPath path, Set<TrustAnchor> anclas) {
        try {
            CertPathValidator validator = CertPathValidator.getInstance("PKIX");
            PKIXRevocationChecker checker = (PKIXRevocationChecker) validator.getRevocationChecker();
            // Solo el certificado del firmante: las intermedias rara vez publican OCSP
            // y consultarlas duplicaría el tiempo de espera.
            checker.setOptions(EnumSet.of(PKIXRevocationChecker.Option.ONLY_END_ENTITY));
            PKIXParameters params = new PKIXParameters(anclas);
            // Con la revocación habilitada, Java usa este checker en lugar del predeterminado
            params.setRevocationEnabled(true);
            params.addCertPathChecker(checker);
            validator.validate(path, params);
            return new Resultado(Estado.VALIDO, "Certificado vigente y no revocado", null);
        } catch (CertPathValidatorException e) {
            CertificateRevokedException revocado = causa(e, CertificateRevokedException.class);
            if (e.getReason() == CertPathValidatorException.BasicReason.REVOKED || revocado != null) {
                return new Resultado(Estado.REVOCADO, "El certificado fue revocado",
                    revocado != null ? revocado.getRevocationDate() : null);
            }
            if (e.getReason() == CertPathValidatorException.BasicReason.UNDETERMINED_REVOCATION_STATUS
                    || e.getReason() == PKIXReason.NO_TRUST_ANCHOR) {
                return new Resultado(Estado.REVOCACION_DESCONOCIDA,
                    "No se pudo consultar la revocación (OCSP/CRL sin respuesta)", null);
            }
            return new Resultado(Estado.REVOCACION_DESCONOCIDA, "No se pudo consultar la revocación: " + e.getMessage(), null);
        } catch (Exception e) {
            return new Resultado(Estado.REVOCACION_DESCONOCIDA, "No se pudo consultar la revocación: " + e.getMessage(), null);
        }
    }

    private static <T extends Throwable> T causa(Throwable e, Class<T> tipo) {
        for (Throwable t = e; t != null; t = t.getCause()) if (tipo.isInstance(t)) return tipo.cast(t);
        return null;
    }

    static List<X509Certificate> cargarPem(String recurso) {
        try (InputStream in = CertValidator.class.getResourceAsStream(recurso)) {
            if (in == null) throw new IllegalStateException("Falta el recurso " + recurso);
            return parsePem(new String(in.readAllBytes(), StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<X509Certificate> parsePem(String pem) {
        List<X509Certificate> certs = new ArrayList<>();
        Matcher m = Pattern.compile("-----BEGIN CERTIFICATE-----([\\s\\S]+?)-----END CERTIFICATE-----").matcher(pem);
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            while (m.find()) {
                byte[] der = Base64.getMimeDecoder().decode(m.group(1));
                certs.add((X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der)));
            }
        } catch (Exception e) {
            throw new IllegalStateException("Certificados de CA inválidos: " + e.getMessage(), e);
        }
        return certs;
    }
}
