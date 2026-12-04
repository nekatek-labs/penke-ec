package com.nekateklabs.penke.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.bouncycastle.asn1.cms.Attribute;
import org.bouncycastle.asn1.cms.AttributeTable;
import org.bouncycastle.asn1.cms.CMSAttributes;
import org.bouncycastle.asn1.cms.Time;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.tsp.TimeStampToken;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * Verificación de las firmas de un PDF: integridad del contenido firmado,
 * certificado (cadena, vigencia a la fecha de firma y revocación), presencia
 * de sello de tiempo RFC 3161 y si el documento cambió tras la última firma.
 */
public final class PdfSignatureVerifier {

    public record Firma(
        CertProfile titular, String entidad, Date fecha, String razon,
        boolean integra, CertValidator.Resultado certificado, boolean valida, String aviso,
        boolean selloTiempo
    ) {}

    public record Resultado(List<Firma> firmas, boolean documentoValido, boolean sinCambiosPosteriores) {}

    private static final JcaX509CertificateConverter CONVERTER = new JcaX509CertificateConverter();

    private PdfSignatureVerifier() {}

    public static Resultado verificar(Path archivo) throws Exception {
        return verificar(archivo, CertValidator.RAICES);
    }

    /** Con otras anclas de confianza (pruebas). */
    static Resultado verificar(Path archivo, Set<TrustAnchor> anclas) throws Exception {
        return verificar(Files.readAllBytes(archivo), anclas);
    }

    /** Verifica un PDF en memoria (Penké Web: el documento no toca el disco). */
    public static Resultado verificar(byte[] pdf) throws Exception {
        return verificar(pdf, CertValidator.RAICES);
    }

    static Resultado verificar(byte[] pdf, Set<TrustAnchor> anclas) throws Exception {
        List<Firma> firmas = new ArrayList<>();
        long finUltimaFirma = 0;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (PDSignature sig : doc.getSignatureDictionaries()) {
                int[] br = sig.getByteRange();
                if (br != null && br.length == 4) finUltimaFirma = Math.max(finUltimaFirma, (long) br[2] + br[3]);
                firmas.add(verificarFirma(sig, pdf, anclas));
            }
        }
        boolean todasValidas = !firmas.isEmpty() && firmas.stream().allMatch(Firma::valida);
        boolean sinCambios = firmas.isEmpty() || sinCambiosPosteriores(pdf, finUltimaFirma);
        return new Resultado(firmas, todasValidas && sinCambios, sinCambios);
    }

    static Firma verificarFirma(PDSignature sig, byte[] pdf, Set<TrustAnchor> anclas) {
        String razon = sig.getReason() != null ? sig.getReason() : "";
        Date fechaDiccionario = sig.getSignDate() != null ? sig.getSignDate().getTime() : null;
        try {
            CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(sig.getSignedContent(pdf)), sig.getContents(pdf));
            SignerInformation si = cms.getSignerInfos().getSigners().iterator().next();
            @SuppressWarnings("unchecked")
            Collection<X509CertificateHolder> holders = cms.getCertificates().getMatches(si.getSID());
            if (holders.isEmpty()) return invalida(razon, fechaDiccionario, "La firma no incluye el certificado del firmante");
            X509Certificate cert = CONVERTER.getCertificate(holders.iterator().next());

            List<X509Certificate> cadena = new ArrayList<>();
            @SuppressWarnings("unchecked")
            Collection<X509CertificateHolder> todos = cms.getCertificates().getMatches(null);
            for (X509CertificateHolder h : todos) cadena.add(CONVERTER.getCertificate(h));

            boolean integra;
            try {
                integra = si.verify(new JcaSimpleSignerInfoVerifierBuilder().build(cert));
            } catch (Exception e) {
                integra = false;
            }

            boolean tieneTsa = tieneSelloDeTiempo(si);
            Date fecha = fechaDeFirma(si, fechaDiccionario);
            CertValidator.Resultado resultado = CertValidator.validar(cert, cadena, fecha, true, anclas);
            // Una revocación posterior a la firma no la invalida
            boolean certOk = resultado.valido()
                || resultado.estado() == CertValidator.Estado.REVOCACION_DESCONOCIDA
                || (resultado.estado() == CertValidator.Estado.REVOCADO
                    && resultado.revocadoEn() != null && resultado.revocadoEn().after(fecha));

            String aviso = !integra ? "El documento fue modificado después de esta firma"
                : !certOk ? resultado.detalle()
                : resultado.estado() == CertValidator.Estado.VALIDO ? ""
                : resultado.detalle();
            return new Firma(CertProfile.from(cert), entidad(cert), fecha, razon, integra, resultado, integra && certOk, aviso, tieneTsa);
        } catch (Exception e) {
            return invalida(razon, fechaDiccionario, "No se pudo leer la firma: " + e.getMessage());
        }
    }

    static boolean tieneSelloDeTiempo(SignerInformation si) {
        AttributeTable noFirmados = si.getUnsignedAttributes();
        if (noFirmados == null) return false;
        Attribute ts = noFirmados.get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken);
        if (ts == null) return false;
        try {
            new TimeStampToken(new CMSSignedData(ts.getAttrValues().getObjectAt(0).toASN1Primitive().getEncoded()));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Sello de tiempo (RFC 3161) si existe; si no, signing-time del CMS; si no, /M del diccionario. */
    static Date fechaDeFirma(SignerInformation si, Date fechaDiccionario) {
        AttributeTable noFirmados = si.getUnsignedAttributes();
        if (noFirmados != null) {
            Attribute ts = noFirmados.get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken);
            if (ts != null) {
                try {
                    return new TimeStampToken(new CMSSignedData(ts.getAttrValues().getObjectAt(0).toASN1Primitive().getEncoded()))
                        .getTimeStampInfo().getGenTime();
                } catch (Exception ignored) {}
            }
        }
        AttributeTable firmados = si.getSignedAttributes();
        if (firmados != null) {
            Attribute st = firmados.get(CMSAttributes.signingTime);
            if (st != null) {
                try {
                    return Time.getInstance(st.getAttrValues().getObjectAt(0)).getDate();
                } catch (Exception ignored) {}
            }
        }
        return fechaDiccionario != null ? fechaDiccionario : new Date();
    }

    /** Nombre de la entidad emisora (O del emisor, p. ej. "FIRMASEGURA S.A.S."). */
    static String entidad(X509Certificate cert) {
        try {
            for (Rdn rdn : new LdapName(cert.getIssuerX500Principal().getName()).getRdns()) {
                if ("O".equalsIgnoreCase(rdn.getType())) return rdn.getValue().toString();
            }
        } catch (Exception ignored) {}
        return cert.getIssuerX500Principal().getName();
    }

    /** Tras la última firma solo puede haber espacios o saltos de línea. */
    static boolean sinCambiosPosteriores(byte[] pdf, long finUltimaFirma) {
        for (long i = finUltimaFirma; i < pdf.length; i++) {
            byte b = pdf[(int) i];
            if (b != '\n' && b != '\r' && b != ' ' && b != '\t' && b != 0) return false;
        }
        return true;
    }

    private static Firma invalida(String razon, Date fecha, String aviso) {
        return new Firma(new CertProfile(CertProfile.Tipo.OTRO, "", "", "", "", ""), "", fecha, razon, false,
            new CertValidator.Resultado(CertValidator.Estado.NO_CONFIABLE, aviso, null), false, aviso, false);
    }
}
