package com.nekateklabs.penke.service;

import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Primitive;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.bouncycastle.asn1.x509.PolicyQualifierInfo;
import org.bouncycastle.asn1.x509.UserNotice;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Datos del titular que se muestran en el sello, según el tipo de certificado.
 * Los campos ausentes quedan como cadena vacía, nunca null.
 *
 * Las entidades de certificación acreditadas en Ecuador publican los datos del
 * titular como extensiones 1.3.6.1.4.1.&lt;PEN de la entidad&gt;.3.&lt;campo&gt;
 * (1 cédula, 2 nombres, 3 y 4 apellidos, 5 cargo, 6 institución,
 * 10 razón social, 11 RUC). El tipo de certificado se declara en sus políticas.
 */
public record CertProfile(
    Tipo tipo, String nombre, String cedula, String ruc, String razonSocial, String cargo
) {
    public enum Tipo { PERSONA_NATURAL, REPRESENTANTE_LEGAL, MIEMBRO_EMPRESA, SELLO_ELECTRONICO, FUNCIONARIO_PUBLICO, OTRO }

    public CertProfile {
        nombre = clean(nombre);
        cedula = clean(cedula);
        ruc = clean(ruc);
        razonSocial = clean(razonSocial);
        cargo = clean(cargo);
    }

    /** true cuando el certificado identifica a una empresa (representante, miembro, sello). */
    public boolean esEmpresa() {
        return !razonSocial.isEmpty();
    }

    /** Cédula con solo los 4 últimos dígitos visibles: el sello es público. */
    public String cedulaEnmascarada() {
        if (cedula.length() <= 4) return cedula;
        return "*".repeat(cedula.length() - 4) + cedula.substring(cedula.length() - 4);
    }

    // ── Lectura del certificado ──────────────────────────────────────────────

    static final Pattern CAMPO_EC = Pattern.compile("1\\.3\\.6\\.1\\.4\\.1\\.(\\d+)\\.3\\.(\\d+)");

    public static CertProfile from(X509Certificate cert) {
        Map<Integer, String> campos = camposTitular(cert);
        String nombre = String.join(" ",
            clean(campos.get(2)), clean(campos.get(3)), clean(campos.get(4))).trim().replaceAll("\\s+", " ");
        if (nombre.isEmpty()) nombre = commonName(cert);
        String cedula = campos.getOrDefault(1, cedulaDelSerialNumber(cert));
        String razonSocial = campos.getOrDefault(10, "");
        String cargo = campos.getOrDefault(5, "");
        String ruc = campos.getOrDefault(11, "");
        Tipo tipo = tipo(textoPoliticas(cert));
        if (tipo == Tipo.OTRO && !clean(razonSocial).isEmpty()) tipo = Tipo.MIEMBRO_EMPRESA;
        if (tipo == Tipo.OTRO && !clean(cedula).isEmpty()) tipo = Tipo.PERSONA_NATURAL;
        return new CertProfile(tipo, nombre, cedula, ruc, razonSocial, cargo);
    }

    /**
     * Campos .3.N de la entidad emisora. Si hubiera extensiones de varias
     * entidades se usa la que aporta más campos.
     */
    static Map<Integer, String> camposTitular(X509Certificate cert) {
        Map<String, Map<Integer, String>> porEntidad = new HashMap<>();
        if (cert.getNonCriticalExtensionOIDs() == null) return Map.of();
        for (String oid : cert.getNonCriticalExtensionOIDs()) {
            Matcher m = CAMPO_EC.matcher(oid);
            if (!m.matches()) continue;
            String valor = textoExtension(cert.getExtensionValue(oid));
            if (valor.isEmpty() || valor.equals(".")) continue;
            porEntidad.computeIfAbsent(m.group(1), k -> new HashMap<>()).put(Integer.parseInt(m.group(2)), valor);
        }
        return porEntidad.values().stream().max((a, b) -> a.size() - b.size()).orElse(Map.of());
    }

    /** Valor de una extensión cuyo contenido es una cadena ASN.1 (UTF8String, PrintableString…). */
    static String textoExtension(byte[] extensionValue) {
        if (extensionValue == null) return "";
        try {
            ASN1Primitive inner = ASN1Primitive.fromByteArray(ASN1OctetString.getInstance(extensionValue).getOctets());
            if (inner instanceof ASN1String s) return s.getString().trim();
        } catch (Exception ignored) {}
        return "";
    }

    /** Textos de las políticas: avisos al usuario (UserNotice) y URLs de CPS. */
    static String textoPoliticas(X509Certificate cert) {
        StringBuilder sb = new StringBuilder();
        try {
            byte[] ext = cert.getExtensionValue(Extension.certificatePolicies.getId());
            if (ext == null) return "";
            CertificatePolicies cp = CertificatePolicies.getInstance(ASN1OctetString.getInstance(ext).getOctets());
            for (PolicyInformation pi : cp.getPolicyInformation()) {
                if (pi.getPolicyQualifiers() == null) continue;
                for (ASN1Encodable q : pi.getPolicyQualifiers()) {
                    PolicyQualifierInfo pqi = PolicyQualifierInfo.getInstance(q);
                    ASN1Encodable v = pqi.getQualifier();
                    if (v instanceof ASN1String s) {
                        sb.append(s.getString()).append(' ');
                    } else {
                        try {
                            UserNotice un = UserNotice.getInstance(v);
                            if (un.getExplicitText() != null) sb.append(un.getExplicitText().getString()).append(' ');
                        } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }

    /** "Certificado de Persona Natural", ".../politicas_representante_legal", etc. */
    static Tipo tipo(String textoPoliticas) {
        String t = clean(textoPoliticas).toLowerCase(Locale.ROOT).replace('_', ' ');
        if (t.contains("representante")) return Tipo.REPRESENTANTE_LEGAL;
        if (t.contains("miembro")) return Tipo.MIEMBRO_EMPRESA;
        if (t.contains("sello")) return Tipo.SELLO_ELECTRONICO;
        if (t.contains("funcionario")) return Tipo.FUNCIONARIO_PUBLICO;
        if (t.contains("persona natural")) return Tipo.PERSONA_NATURAL;
        return Tipo.OTRO;
    }

    /** Algunas entidades ponen "cedula-secuencia" en serialNumber del subject. */
    static String cedulaDelSerialNumber(X509Certificate cert) {
        String sn = rdn(cert, "SERIALNUMBER");
        Matcher m = Pattern.compile("^(\\d{10})(?:\\D|$)").matcher(sn);
        return m.find() ? m.group(1) : "";
    }

    public static String commonName(X509Certificate cert) {
        String cn = rdn(cert, "CN");
        return cn.isEmpty() ? cert.getSubjectX500Principal().getName() : cn;
    }

    static String rdn(X509Certificate cert, String type) {
        try {
            for (Rdn rdn : new LdapName(cert.getSubjectX500Principal().getName("RFC2253",
                    Map.of("2.5.4.5", "SERIALNUMBER"))).getRdns()) {
                if (type.equalsIgnoreCase(rdn.getType())) return rdn.getValue().toString();
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}
