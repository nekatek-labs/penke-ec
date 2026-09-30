package com.nekateklabs.penke.service;

import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.DERSet;
import org.bouncycastle.asn1.cms.Attribute;
import org.bouncycastle.asn1.cms.AttributeTable;
import org.bouncycastle.asn1.cms.CMSAttributes;
import org.bouncycastle.asn1.ess.ESSCertIDv2;
import org.bouncycastle.asn1.ess.SigningCertificateV2;
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.IssuerSerial;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.CMSAttributeTableGenerator;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.DefaultSignedAttributeTableGenerator;
import org.bouncycastle.cms.SignerInfoGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

/**
 * Genera el contenedor CMS de una firma PAdES (SubFilter ETSI.CAdES.detached).
 *
 * Atributos firmados: content-type, message-digest y signing-certificate-v2.
 * No incluye signing-time: en PAdES la fecha va en la entrada /M del
 * diccionario de firma (ETSI EN 319 142-1).
 *
 * La clave privada puede venir de un .p12 o del almacén Windows-MY (token):
 * no se fija proveedor JCA para que Java elija el que corresponde a la clave.
 */
public class CmsSignatureSigner implements SignatureInterface {

    private final PrivateKey privateKey;
    private final List<X509Certificate> chain;

    public CmsSignatureSigner(PrivateKey privateKey, Certificate[] chain) {
        if (privateKey == null) throw new IllegalArgumentException("Clave privada no disponible");
        if (chain == null || chain.length == 0) throw new IllegalArgumentException("Cadena de certificados vacía");
        this.privateKey = privateKey;
        this.chain = new ArrayList<>();
        for (Certificate c : chain) this.chain.add((X509Certificate) c);
    }

    public X509Certificate signerCertificate() {
        return chain.get(0);
    }

    @Override
    public byte[] sign(InputStream content) throws IOException {
        try {
            X509Certificate signer = signerCertificate();
            ContentSigner contentSigner = new JcaContentSignerBuilder(signatureAlgorithm(privateKey))
                .build(privateKey);

            SignerInfoGenerator signerInfo = new JcaSignerInfoGeneratorBuilder(
                    new JcaDigestCalculatorProviderBuilder().build())
                .setSignedAttributeGenerator(new PadesSignedAttributes(signingCertificateV2(signer)))
                .build(contentSigner, signer);

            CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
            generator.addSignerInfoGenerator(signerInfo);
            generator.addCertificates(new JcaCertStore(chain));

            CMSSignedData signed = generator.generate(new CMSProcessableByteArray(content.readAllBytes()), false);
            return signed.getEncoded();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("No se pudo generar la firma CMS: " + e.getMessage(), e);
        }
    }

    static String signatureAlgorithm(PrivateKey key) {
        String alg = key.getAlgorithm();
        if ("EC".equalsIgnoreCase(alg) || "ECDSA".equalsIgnoreCase(alg)) return "SHA256withECDSA";
        return "SHA256withRSA";
    }

    static Attribute signingCertificateV2(X509Certificate cert) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        X509CertificateHolder holder = new X509CertificateHolder(cert.getEncoded());
        IssuerSerial issuerSerial = new IssuerSerial(
            new GeneralNames(new GeneralName(holder.getIssuer())), holder.getSerialNumber());
        ESSCertIDv2 certId = new ESSCertIDv2(
            new AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256), hash, issuerSerial);
        return new Attribute(
            PKCSObjectIdentifiers.id_aa_signingCertificateV2,
            new DERSet(new SigningCertificateV2(new ESSCertIDv2[]{ certId })));
    }

    /** Atributos por defecto de BouncyCastle, sin signing-time y con signing-certificate-v2. */
    private static final class PadesSignedAttributes implements CMSAttributeTableGenerator {
        private final Attribute signingCertificate;

        PadesSignedAttributes(Attribute signingCertificate) {
            this.signingCertificate = signingCertificate;
        }

        @Override
        @SuppressWarnings({"rawtypes", "unchecked"})
        public AttributeTable getAttributes(Map parameters) {
            ASN1EncodableVector v = new ASN1EncodableVector();
            v.add(signingCertificate);
            AttributeTable base = new DefaultSignedAttributeTableGenerator(new AttributeTable(v))
                .getAttributes(parameters);
            Hashtable table = base.toHashtable();
            table.remove(CMSAttributes.signingTime);
            return new AttributeTable(table);
        }
    }
}
