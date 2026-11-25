package com.nekateklabs.penke.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.SignerInfoGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.DefaultSignatureAlgorithmIdentifierFinder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.util.encoders.Hex;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;

/**
 * Firma PAdES en dos pasos, para Penké Web: la clave privada nunca sale del
 * navegador.
 *
 * <ol>
 *   <li>{@link PenkeSigner#prepare} deja la revisión con el sello y el /Contents
 *       vacío; {@link #atributosFirmados} devuelve lo que el navegador firma
 *       (los atributos firmados del CMS, iguales a los de {@link CmsSignatureSigner}).</li>
 *   <li>{@link #completar} recibe esa firma, la verifica con la clave pública del
 *       certificado, arma el CMS y lo escribe dentro del /Contents.</li>
 * </ol>
 *
 * No hay estado entre los pasos: el segundo vuelve a calcular todo a partir del
 * PDF preparado, así que un PDF o una firma alterados simplemente no verifican.
 */
public final class FirmaDiferida {

    /** La firma del navegador no corresponde al certificado o a este documento. */
    public static class FirmaInvalida extends Exception {
        public FirmaInvalida(String msg) { super(msg); }
    }

    private FirmaDiferida() {}

    /** Algoritmo con el que el navegador debe firmar (RSA o ECDSA con SHA-256). */
    public static String algoritmo(X509Certificate firmante) {
        String alg = firmante.getPublicKey().getAlgorithm();
        return "EC".equalsIgnoreCase(alg) || "ECDSA".equalsIgnoreCase(alg) ? "SHA256withECDSA" : "SHA256withRSA";
    }

    /**
     * DER de los atributos firmados (SET OF Attribute) para estos bytes del
     * ByteRange: es exactamente lo que la clave privada debe firmar.
     *
     * @param cadena el certificado del firmante primero y luego su cadena
     */
    public static byte[] atributosFirmados(byte[] contenido, List<X509Certificate> cadena) throws IOException {
        Capturador capturador = new Capturador(algoritmo(cadena.get(0)), null, cadena.get(0));
        generar(contenido, cadena, capturador);
        return capturador.capturado();
    }

    /**
     * Incrusta la firma del navegador en el PDF preparado.
     *
     * @return el PDF firmado (la revisión preparada con el CMS en su /Contents)
     */
    public static byte[] completar(byte[] preparado, List<X509Certificate> cadena, byte[] firma)
            throws IOException, FirmaInvalida {
        Hueco hueco = hueco(preparado);
        byte[] contenido = new byte[hueco.fin1() + (preparado.length - hueco.inicio2())];
        System.arraycopy(preparado, 0, contenido, 0, hueco.fin1());
        System.arraycopy(preparado, hueco.inicio2(), contenido, hueco.fin1(), preparado.length - hueco.inicio2());

        Capturador entrega = new Capturador(algoritmo(cadena.get(0)), firma, cadena.get(0));
        byte[] cms;
        try {
            cms = generar(contenido, cadena, entrega);
        } catch (IOException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof FirmaInvalidaRuntime f) throw new FirmaInvalida(f.getMessage());
            }
            throw e;
        } catch (FirmaInvalidaRuntime e) {
            throw new FirmaInvalida(e.getMessage());
        }

        byte[] hex = Hex.toHexString(cms).toUpperCase().getBytes(StandardCharsets.US_ASCII);
        int espacio = hueco.inicio2() - hueco.fin1() - 2; // sin los delimitadores < >
        if (hex.length > espacio) throw new IOException("La firma no cabe en el espacio reservado del PDF");
        byte[] firmado = Arrays.copyOf(preparado, preparado.length);
        System.arraycopy(hex, 0, firmado, hueco.fin1() + 1, hex.length);
        return firmado;
    }

    /** Dónde está el /Contents vacío de la última firma: [0, fin1) y [inicio2, fin). */
    record Hueco(int fin1, int inicio2) {}

    static Hueco hueco(byte[] preparado) throws IOException {
        int[] br;
        try (PDDocument doc = Loader.loadPDF(preparado)) {
            PDSignature ultima = doc.getLastSignatureDictionary();
            if (ultima == null) throw new IOException("El PDF preparado no tiene una firma pendiente");
            br = ultima.getByteRange();
        }
        if (br == null || br.length != 4 || br[0] != 0) throw new IOException("ByteRange inválido");
        int fin1 = br[1], inicio2 = br[2];
        if ((long) inicio2 + br[3] != preparado.length || inicio2 <= fin1 + 2) {
            throw new IOException("El PDF preparado fue modificado después de prepararlo");
        }
        if (preparado[fin1] != '<' || preparado[inicio2 - 1] != '>') throw new IOException("/Contents no encontrado");
        for (int i = fin1 + 1; i < inicio2 - 1; i++) {
            if (preparado[i] != '0') throw new IOException("Este PDF ya tiene la firma incrustada");
        }
        return new Hueco(fin1, inicio2);
    }

    private static byte[] generar(byte[] contenido, List<X509Certificate> cadena, Capturador signer) throws IOException {
        try {
            X509Certificate firmante = cadena.get(0);
            SignerInfoGenerator info = new JcaSignerInfoGeneratorBuilder(new JcaDigestCalculatorProviderBuilder().build())
                .setSignedAttributeGenerator(new CmsSignatureSigner.PadesSignedAttributes(
                    CmsSignatureSigner.signingCertificateV2(firmante)))
                .build(signer, firmante);
            CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
            generator.addSignerInfoGenerator(info);
            generator.addCertificates(new JcaCertStore(cadena));
            return generator.generate(new CMSProcessableByteArray(contenido), false).getEncoded();
        } catch (FirmaInvalidaRuntime e) {
            throw e;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("No se pudo armar la firma CMS: " + e.getMessage(), e);
        }
    }

    /** BouncyCastle no deja lanzar excepciones verificadas desde getSignature(). */
    static final class FirmaInvalidaRuntime extends RuntimeException {
        FirmaInvalidaRuntime(String msg) { super(msg); }
    }

    /**
     * ContentSigner que no firma: captura los atributos firmados que le pasa
     * BouncyCastle y, si trae la firma del navegador, la verifica y la entrega.
     */
    private static final class Capturador implements ContentSigner {
        private final String algoritmo;
        private final byte[] firma;
        private final X509Certificate firmante;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        Capturador(String algoritmo, byte[] firma, X509Certificate firmante) {
            this.algoritmo = algoritmo;
            this.firma = firma;
            this.firmante = firmante;
        }

        byte[] capturado() { return buffer.toByteArray(); }

        @Override
        public AlgorithmIdentifier getAlgorithmIdentifier() {
            return new DefaultSignatureAlgorithmIdentifierFinder().find(algoritmo);
        }

        @Override
        public OutputStream getOutputStream() { return buffer; }

        @Override
        public byte[] getSignature() {
            if (firma == null) return new byte[256]; // solo se querían los atributos
            try {
                Signature s = Signature.getInstance(algoritmo);
                s.initVerify(firmante.getPublicKey());
                s.update(buffer.toByteArray());
                if (!s.verify(firma)) throw new FirmaInvalidaRuntime("La firma no corresponde a este documento o a este certificado");
            } catch (FirmaInvalidaRuntime e) {
                throw e;
            } catch (Exception e) {
                throw new FirmaInvalidaRuntime("La firma no es válida: " + e.getMessage());
            }
            return firma;
        }
    }
}
