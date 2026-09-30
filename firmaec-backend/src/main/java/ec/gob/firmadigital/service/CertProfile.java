package ec.gob.firmadigital.service;

import ec.gob.firmadigital.libreria.certificate.CertEcUtils;
import ec.gob.firmadigital.libreria.certificate.to.DatosUsuario;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import java.security.cert.X509Certificate;
import java.util.Locale;

/**
 * Datos del titular que se muestran en el sello, según el tipo de certificado.
 * Los campos ausentes quedan como cadena vacía, nunca null.
 */
public record CertProfile(
    Tipo tipo, String nombre, String cedula, String ruc, String razonSocial, String cargo
) {
    public enum Tipo { PERSONA_NATURAL, REPRESENTANTE_LEGAL, MIEMBRO_EMPRESA, SELLO_ELECTRONICO, OTRO }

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

    public static CertProfile from(X509Certificate cert) {
        DatosUsuario datos = null;
        try {
            datos = CertEcUtils.getDatosUsuarios(cert);
        } catch (Exception ignored) {
            // Certificado de una entidad no reconocida por FirmaEC: se usa el CN.
        }
        if (datos == null) {
            return new CertProfile(Tipo.OTRO, commonName(cert), "", "", "", "");
        }
        String nombre = (clean(datos.getNombre()) + " " + clean(datos.getApellido())).trim();
        if (nombre.isEmpty()) nombre = commonName(cert);
        return new CertProfile(tipo(datos.getTipoCertificado()), nombre,
            datos.getCedula(), datos.getRuc(), datos.getRazonSocial(), datos.getCargo());
    }

    /** FirmaEC devuelve textos como "Representante Legal (EXT)" o "Persona Natural". */
    static Tipo tipo(String tipoCertificado) {
        String t = clean(tipoCertificado).toLowerCase(Locale.ROOT);
        if (t.contains("representante")) return Tipo.REPRESENTANTE_LEGAL;
        if (t.contains("miembro")) return Tipo.MIEMBRO_EMPRESA;
        if (t.contains("sello")) return Tipo.SELLO_ELECTRONICO;
        if (t.contains("persona natural")) return Tipo.PERSONA_NATURAL;
        return Tipo.OTRO;
    }

    static String commonName(X509Certificate cert) {
        try {
            for (Rdn rdn : new LdapName(cert.getSubjectX500Principal().getName()).getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) return rdn.getValue().toString();
            }
        } catch (Exception ignored) {}
        return cert.getSubjectX500Principal().getName();
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}
