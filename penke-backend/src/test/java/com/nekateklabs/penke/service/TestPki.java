package com.nekateklabs.penke.service;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERUTF8String;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.DisplayText;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.bouncycastle.asn1.x509.PolicyQualifierId;
import org.bouncycastle.asn1.x509.PolicyQualifierInfo;
import org.bouncycastle.asn1.x509.UserNotice;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** PKI de prueba: una CA y certificados de titular con extensiones al estilo ecuatoriano. */
final class TestPki {

    static final String PEN = "61305";
    private static final AtomicLong SERIE = new AtomicLong(1000);

    final KeyPair caKeys;
    final X509Certificate ca;

    TestPki() throws Exception {
        caKeys = keys();
        X500Name name = new X500Name("CN=CA DE PRUEBA,O=PRUEBA S.A.,C=EC");
        var b = new JcaX509v3CertificateBuilder(name, BigInteger.ONE, daysFromNow(-1), daysFromNow(3650), name, caKeys.getPublic());
        b.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        b.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        ca = new JcaX509CertificateConverter().getCertificate(b.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));
    }

    Set<TrustAnchor> anclas() {
        return Set.of(new TrustAnchor(ca, null));
    }

    record Titular(KeyPair keys, X509Certificate cert) {}

    /** @param campos número de campo .3.N → valor; @param politica texto del aviso de la política */
    Titular titular(String cn, Map<Integer, String> campos, String politica, Date desde, Date hasta) throws Exception {
        KeyPair kp = keys();
        var b = new JcaX509v3CertificateBuilder(new X500Name("CN=CA DE PRUEBA,O=PRUEBA S.A.,C=EC"),
            BigInteger.valueOf(SERIE.incrementAndGet()), desde, hasta, new X500Name("CN=" + cn + ",O=PRUEBA S.A.,C=EC"), kp.getPublic());
        b.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        for (var c : campos.entrySet()) {
            b.addExtension(new ASN1ObjectIdentifier("1.3.6.1.4.1." + PEN + ".3." + c.getKey()), false, new DERUTF8String(c.getValue()));
        }
        if (politica != null) {
            PolicyQualifierInfo aviso = new PolicyQualifierInfo(PolicyQualifierId.id_qt_unotice,
                new UserNotice(null, new DisplayText(DisplayText.CONTENT_TYPE_UTF8STRING, politica)));
            b.addExtension(Extension.certificatePolicies, false, new CertificatePolicies(new PolicyInformation(
                new ASN1ObjectIdentifier("1.3.6.1.4.1." + PEN + ".2.1.1"), new DERSequence(aviso))));
        }
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(
            b.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));
        return new Titular(kp, cert);
    }

    Titular representanteLegal() throws Exception {
        return titular("CHARLIE ALEXANDER CARDENAS TOLEDO", Map.of(
            1, "1712345675", 2, "CHARLIE ALEXANDER", 3, "CARDENAS", 4, "TOLEDO",
            5, "GERENTE GENERAL", 10, "NEKATEKLABS S.A.S.", 11, "1999320380001"),
            "Certificado de Representante Legal", daysFromNow(-1), daysFromNow(365));
    }

    static Date daysFromNow(int days) {
        return new Date(System.currentTimeMillis() + days * 86_400_000L);
    }

    static KeyPair keys() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }
}
