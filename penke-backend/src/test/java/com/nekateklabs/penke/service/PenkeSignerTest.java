package com.nekateklabs.penke.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.bouncycastle.asn1.cms.CMSAttributes;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PenkeSignerTest {

    static KeyPair keys;
    static X509Certificate cert;

    static final CertProfile PERSONA = new CertProfile(CertProfile.Tipo.PERSONA_NATURAL,
        "MARÍA JOSÉ PEÑA", "1712345678", "", "", "");

    @TempDir
    Path tmp;

    @BeforeAll
    static void crearCertificado() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keys = gen.generateKeyPair();
        X500Name name = new X500Name("CN=MARÍA JOSÉ PEÑA,O=EMPRESA DE PRUEBA S.A.,C=EC");
        Date now = new Date();
        cert = new JcaX509CertificateConverter().getCertificate(
            new JcaX509v3CertificateBuilder(name, BigInteger.valueOf(42),
                new Date(now.getTime() - 3_600_000), new Date(now.getTime() + 86_400_000),
                name, keys.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
    }

    private Path pdfDePrueba() throws IOException {
        Path file = tmp.resolve("original.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (int i = 1; i <= 2; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(72, 760);
                    cs.showText("Documento de prueba, página " + i);
                    cs.endText();
                }
            }
            doc.save(file.toFile());
        }
        return file;
    }

    private PenkeSigner signer() {
        return new PenkeSigner(new CmsSignatureSigner(keys.getPrivate(), new Certificate[]{ cert }));
    }

    private static PenkeSigner.Request visible(int page, float left, float bottom) {
        return new PenkeSigner.Request("MARÍA JOSÉ PEÑA", "Aprobación", "Loja", Calendar.getInstance(),
            page, left, bottom, 110, 36,
            new PenkeStampPainter(PERSONA, "30/09/2026 10:32:00 UTC-05:00", null));
    }

    /** Verifica criptográficamente cada firma del PDF y devuelve cuántas hay. */
    private static List<PDSignature> verificarTodas(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<PDSignature> sigs = doc.getSignatureDictionaries();
            for (PDSignature sig : sigs) {
                int[] br = sig.getByteRange();
                assertEquals(0, br[0], "ByteRange debe empezar en 0");
                byte[] contents = sig.getContents(pdf);
                byte[] signedContent = sig.getSignedContent(pdf);
                CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(signedContent), contents);
                SignerInformation info = cms.getSignerInfos().getSigners().iterator().next();
                assertTrue(info.verify(new JcaSimpleSignerInfoVerifierBuilder().build(cert)),
                    "La firma CMS no verifica");
                assertNotNull(info.getSignedAttributes().get(PKCSObjectIdentifiers.id_aa_signingCertificateV2),
                    "Falta signing-certificate-v2");
                assertNull(info.getSignedAttributes().get(CMSAttributes.signingTime),
                    "PAdES no debe incluir signing-time");
            }
            return sigs;
        }
    }

    @Test
    void firma_visible_es_pades_y_verifica() throws Exception {
        byte[] firmado = signer().sign(pdfDePrueba(), visible(1, 400, 60));

        List<PDSignature> sigs = verificarTodas(firmado);
        assertEquals(1, sigs.size());
        PDSignature sig = sigs.get(0);
        assertEquals("ETSI.CAdES.detached", sig.getSubFilter());
        assertEquals("Adobe.PPKLite", sig.getFilter());
        assertEquals("Aprobación", sig.getReason());
        assertEquals("Loja", sig.getLocation());

        int[] br = sig.getByteRange();
        assertEquals(firmado.length, br[2] + br[3], "ByteRange debe cubrir hasta el final del archivo");
    }

    @Test
    void sello_queda_en_la_pagina_y_posicion_pedidas() throws Exception {
        byte[] firmado = signer().sign(pdfDePrueba(), visible(2, 400, 60));

        try (PDDocument doc = Loader.loadPDF(firmado)) {
            PDSignatureField field = doc.getSignatureFields().get(0);
            PDAnnotationWidget widget = field.getWidgets().get(0);
            PDRectangle r = widget.getRectangle();
            assertEquals(400, r.getLowerLeftX(), 0.01);
            assertEquals(60, r.getLowerLeftY(), 0.01);
            assertEquals(110, r.getWidth(), 0.01);
            assertEquals(36, r.getHeight(), 0.01);
            assertNotNull(widget.getAppearance().getNormalAppearance(), "El sello debe tener apariencia");
            assertTrue(doc.getPage(1).getAnnotations().stream()
                .anyMatch(a -> a.getCOSObject() == widget.getCOSObject()), "El sello debe estar en la página 2");
            assertTrue(doc.getPage(0).getAnnotations().isEmpty(), "La página 1 no debe tener sello");
        }
    }

    @Test
    void sello_escalado_ocupa_el_tamano_pedido() throws Exception {
        float w = com.nekateklabs.penke.api.StampGeometry.width(0.6f);
        float h = com.nekateklabs.penke.api.StampGeometry.height(0.6f);
        byte[] firmado = signer().sign(pdfDePrueba(), new PenkeSigner.Request("MARÍA JOSÉ PEÑA", "", "", Calendar.getInstance(),
            1, 50, 50, w, h, new PenkeStampPainter(PERSONA, "30/09/2026", "https://penke.nekateklabs.com/v/x")));
        assertEquals(1, verificarTodas(firmado).size());
        try (PDDocument doc = Loader.loadPDF(firmado)) {
            PDRectangle r = doc.getSignatureFields().get(0).getWidgets().get(0).getRectangle();
            assertEquals(102, r.getWidth(), 0.01);
            assertEquals(33.6, r.getHeight(), 0.01);
        }
    }

    @Test
    void segunda_firma_no_invalida_la_primera() throws Exception {
        byte[] primera = signer().sign(pdfDePrueba(), visible(1, 60, 60));
        Path intermedio = tmp.resolve("una-firma.pdf");
        Files.write(intermedio, primera);

        byte[] segunda = signer().sign(intermedio, visible(1, 300, 60));

        // Guardado incremental: el PDF con una firma es prefijo exacto del de dos firmas
        assertArrayEquals(primera, java.util.Arrays.copyOf(segunda, primera.length));
        assertEquals(2, verificarTodas(segunda).size());
    }

    @Test
    void mismo_sello_en_varias_hojas_son_firmas_validas_encadenadas() throws Exception {
        PenkeSigner s = signer();
        byte[] pdf = Files.readAllBytes(pdfDePrueba());
        for (int pagina = 1; pagina <= 2; pagina++) {
            pdf = s.sign(pdf, visible(pagina, 400, 60));
        }

        assertEquals(2, verificarTodas(pdf).size());
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (int i = 0; i < 2; i++) {
                assertEquals(1, doc.getPage(i).getAnnotations().size(), "Cada hoja debe llevar su sello");
                assertEquals(400, doc.getPage(i).getAnnotations().get(0).getRectangle().getLowerLeftX(), 0.01);
            }
        }
    }

    @Test
    void sin_estampado_crea_firma_invisible() throws Exception {
        PenkeSigner.Request req = new PenkeSigner.Request("MARÍA JOSÉ PEÑA", "", "", Calendar.getInstance(),
            1, 0, 0, 0, 0, null);
        byte[] firmado = signer().sign(pdfDePrueba(), req);

        assertEquals(1, verificarTodas(firmado).size());
        try (PDDocument doc = Loader.loadPDF(firmado)) {
            PDRectangle r = doc.getSignatureFields().get(0).getWidgets().get(0).getRectangle();
            assertTrue(r == null || r.getWidth() == 0, "Una firma invisible no debe tener área visible");
        }
    }

    @Test
    void pagina_fuera_de_rango_es_rechazada() throws Exception {
        Path pdf = pdfDePrueba();
        assertThrows(IllegalArgumentException.class, () -> signer().sign(pdf, visible(3, 60, 60)));
    }

    @Test
    void nombre_largo_se_reparte_en_dos_lineas_y_se_recorta() throws Exception {
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        List<String> lines = PenkeStampPainter.wrap(
            "MARÍA JOSÉ DE LOS ÁNGELES PEÑA VILLAVICENCIO CASTILLO DE LA TORRE ESPINOZA",
            bold, 7f, 105f, 2);
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).endsWith("..."));
        for (String l : lines) assertTrue(bold.getStringWidth(l) / 1000f * 7f <= 105f, "Línea demasiado ancha: " + l);
    }

    @Test
    void caracteres_fuera_de_winansi_no_rompen_el_sello() {
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        assertEquals("PEÑA ?", PenkeStampPainter.safe(font, "PEÑA 漢"));
    }
}
