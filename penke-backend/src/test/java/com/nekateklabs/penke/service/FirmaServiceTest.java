package com.nekateklabs.penke.service;

import com.nekateklabs.penke.service.FirmaService.Credencial;
import com.nekateklabs.penke.service.FirmaService.FirmaException;
import com.nekateklabs.penke.service.FirmaService.Sello;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FirmaServiceTest {

    static final char[] CLAVE = "secreta123".toCharArray();
    static KeyPair keys;
    static X509Certificate cert;

    @TempDir
    Path tmp;

    @BeforeAll
    static void crearCertificado() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keys = gen.generateKeyPair();
        X500Name name = new X500Name("CN=ANA LUCÍA TORRES,C=EC");
        Date now = new Date();
        cert = new JcaX509CertificateConverter().getCertificate(
            new JcaX509v3CertificateBuilder(name, BigInteger.valueOf(7),
                new Date(now.getTime() - 86_400_000L), new Date(now.getTime() + 86_400_000L * 365),
                name, keys.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
    }

    private Path p12() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("firma", keys.getPrivate(), CLAVE, new Certificate[]{ cert });
        Path p = tmp.resolve("cert.p12");
        try (OutputStream out = Files.newOutputStream(p)) { ks.store(out, CLAVE); }
        return p;
    }

    private Path pdf(int paginas) throws Exception {
        Path p = tmp.resolve("contrato.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < paginas; i++) doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(p.toFile());
        }
        return p;
    }

    private static String codigo(Executable e) {
        return assertThrows(FirmaException.class, e::run).code();
    }

    interface Executable { void run() throws Exception; }

    @Test
    void clave_incorrecta_da_error_de_carga() throws Exception {
        Path p12 = p12();
        assertEquals("CERT_LOAD_FAILED", codigo(() -> FirmaService.archivo(p12, "otra".toCharArray())));
        assertEquals("MISSING_FIELD", codigo(() -> FirmaService.archivo(p12, null)));
        assertEquals("MISSING_FIELD", codigo(() -> FirmaService.archivo(null, CLAVE)));
    }

    @Test
    void documento_y_sellos_se_validan_antes_de_firmar() throws Exception {
        Path doc = pdf(2);
        List<Sello> uno = List.of(new Sello(1, 400, 60, 1.0));

        assertEquals("MISSING_FIELD", codigo(() -> FirmaService.validarDocumento(null, true, uno)));
        assertEquals("DOCUMENT_NOT_FOUND",
            codigo(() -> FirmaService.validarDocumento(tmp.resolve("no.pdf"), true, uno)));
        List<Sello> muchos = java.util.Collections.nCopies(FirmaService.MAX_SELLOS + 1, uno.get(0));
        assertEquals("TOO_MANY_STAMPS", codigo(() -> FirmaService.validarDocumento(doc, true, muchos)));

        assertEquals("INVALID_PAGE",
            codigo(() -> FirmaService.validarSellos(doc, true, List.of(new Sello(3, 10, 10, 1.0)))));
        FirmaException fuera = assertThrows(FirmaException.class,
            () -> FirmaService.validarSellos(doc, true, List.of(new Sello(1, 500, 60, 1.0))));
        assertEquals("STAMP_OUT_OF_BOUNDS", fuera.code());
        assertTrue(fuera.extra().containsKey("suggestedLeft"));

        // Sin sello visible no importa la posición
        FirmaService.validarSellos(doc, false, List.of(new Sello(9, -1, -1, 1.0)));
    }

    @Test
    void firma_cada_sello_y_guarda_sin_pisar() throws Exception {
        Path doc = pdf(2);
        Credencial c = FirmaService.archivo(p12(), CLAVE);
        assertEquals(cert, c.cert());

        FirmaService servicio = new FirmaService(new VerificationRegistry("http://127.0.0.1:1", tmp.resolve("cola")));
        List<Sello> sellos = List.of(new Sello(1, 380, 60, 1.0), new Sello(2, 40, 700, 0.75));
        FirmaService.validarSellos(doc, true, sellos);
        FirmaService.Firma firma = servicio.firmar(c, doc, true, sellos, "Aprobado", "Loja", false);

        assertNull(firma.verificacionId(), "Sin QR verificable no se publica registro");
        try (PDDocument firmado = Loader.loadPDF(firma.pdf())) {
            assertEquals(2, firmado.getSignatureDictionaries().size(), "Una firma por sello");
        }

        Path salida = FirmaService.guardar(firma.pdf(), doc, tmp);
        assertEquals("contrato_penke.pdf", salida.getFileName().toString());
        Path otra = FirmaService.guardar(firma.pdf(), doc, tmp);
        assertEquals("contrato_penke_2.pdf", otra.getFileName().toString());
        assertTrue(Files.size(otra) > 0);
    }
}
