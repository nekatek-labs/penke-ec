package com.nekateklabs.penke.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.Collections;

/** Carga de certificados de firma: archivos .p12/.pfx y el almacén de Windows (tokens). */
public final class KeyStores {

    /** Contraseña incorrecta o archivo que no es un PKCS#12. */
    public static class ClaveIncorrecta extends Exception {
        public ClaveIncorrecta(String msg, Throwable cause) { super(msg, cause); }
    }

    private KeyStores() {}

    public static KeyStore pkcs12(Path archivo, char[] clave) throws IOException, ClaveIncorrecta {
        try (InputStream in = Files.newInputStream(archivo)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, clave);
            return ks;
        } catch (IOException e) {
            // PKCS12 señala la contraseña incorrecta como IOException con causa UnrecoverableKeyException
            if (e.getCause() instanceof java.security.UnrecoverableKeyException || e.getMessage() != null
                    && e.getMessage().toLowerCase().contains("password")) {
                throw new ClaveIncorrecta("Contraseña incorrecta", e);
            }
            throw e;
        } catch (Exception e) {
            throw new ClaveIncorrecta("No se pudo abrir el certificado: " + e.getMessage(), e);
        }
    }

    public static KeyStore windows() throws Exception {
        KeyStore ks = KeyStore.getInstance("Windows-MY");
        ks.load(null, null);
        return ks;
    }

    /**
     * Alias con clave privada apto para firmar: se prefiere el que tiene
     * nonRepudiation (firma electrónica) y luego digitalSignature.
     */
    public static String aliasDeFirma(KeyStore ks) throws KeyStoreException {
        String digital = null, cualquiera = null;
        for (String alias : Collections.list(ks.aliases())) {
            if (!ks.isKeyEntry(alias)) continue;
            if (!(ks.getCertificate(alias) instanceof X509Certificate cert)) continue;
            if (cualquiera == null) cualquiera = alias;
            boolean[] ku = cert.getKeyUsage();
            if (ku == null) continue;
            if (ku.length > 1 && ku[1]) return alias;           // nonRepudiation
            if (ku[0] && digital == null) digital = alias;      // digitalSignature
        }
        String alias = digital != null ? digital : cualquiera;
        if (alias == null) throw new KeyStoreException("El certificado no contiene una clave privada para firmar");
        return alias;
    }
}
