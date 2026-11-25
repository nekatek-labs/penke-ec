package com.nekateklabs.penke.service;

import com.nekateklabs.penke.api.StampGeometry;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Calendar;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Penké Web: firma en dos pasos con la clave fuera del motor. */
class FirmaDiferidaTest {

    static TestPki pki;
    static TestPki.Titular titular;
    static List<X509Certificate> cadena;

    @TempDir
    Path tmp;

    @BeforeAll
    static void preparar() throws Exception {
        pki = new TestPki();
        titular = pki.representanteLegal();
        cadena = List.of(titular.cert(), pki.ca);
    }

    static byte[] pdfDePrueba(int paginas) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 1; i <= paginas; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    cs.newLineAtOffset(72, 760);
                    cs.showText("Contrato de prueba - pagina " + i);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    static PenkeSigner.Request solicitud(int pagina) {
        CertProfile perfil = CertProfile.from(titular.cert());
        PenkeStampPainter painter = new PenkeStampPainter(perfil, "25/11/2026 10:00:00 UTC-05:00",
            PenkeStampPainter.qrTexto(perfil, "2026-11-25T10:00:00-05:00"));
        return new PenkeSigner.Request(perfil.nombre(), "Firmado con Penké Web", "Loja, Ecuador",
            Calendar.getInstance(), pagina, 380, 40, StampGeometry.width(1), StampGeometry.height(1), painter);
    }

    /** Lo que hace el navegador: firmar los atributos con la clave privada del .p12. */
    static byte[] firmarEnNavegador(byte[] atributos, PrivateKey clave) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(clave);
        s.update(atributos);
        return s.sign();
    }

    static byte[] firmar(byte[] pdf, int pagina) throws Exception {
        PenkeSigner.Prepared prep = PenkeSigner.prepare(pdf, solicitud(pagina));
        byte[] atributos = FirmaDiferida.atributosFirmados(prep.contenido(), cadena);
        return FirmaDiferida.completar(prep.pdf(), cadena, firmarEnNavegador(atributos, titular.keys().getPrivate()));
    }

    PdfSignatureVerifier.Resultado verificar(byte[] pdf) throws Exception {
        Path archivo = tmp.resolve("firmado-" + System.nanoTime() + ".pdf");
        Files.write(archivo, pdf);
        return PdfSignatureVerifier.verificar(archivo, pki.anclas());
    }

    @Test
    void laFirmaEnDosPasosEsUnaFirmaPadesValida() throws Exception {
        byte[] firmado = firmar(pdfDePrueba(1), 1);

        PdfSignatureVerifier.Resultado r = verificar(firmado);
        assertEquals(1, r.firmas().size());
        PdfSignatureVerifier.Firma f = r.firmas().get(0);
        assertTrue(f.integra(), "el CMS debe cubrir exactamente el documento");
        assertTrue(f.valida(), f.aviso());
        assertTrue(r.documentoValido());
        assertEquals("CHARLIE ALEXANDER CARDENAS TOLEDO", f.titular().nombre());
    }

    @Test
    void losAtributosSonLosMismosQueFirmaElEscritorio() throws Exception {
        // Mismos bytes firmados → mismos atributos (sin signing-time: PAdES usa /M)
        PenkeSigner.Prepared prep = PenkeSigner.prepare(pdfDePrueba(1), solicitud(1));
        byte[] a = FirmaDiferida.atributosFirmados(prep.contenido(), cadena);
        byte[] b = FirmaDiferida.atributosFirmados(prep.contenido(), cadena);
        assertArrayEquals(a, b, "los atributos deben ser deterministas para poder firmarlos fuera");
        assertEquals("SHA256withRSA", FirmaDiferida.algoritmo(titular.cert()));
    }

    @Test
    void unaSegundaFirmaNoRompeLaPrimera() throws Exception {
        byte[] dos = firmar(firmar(pdfDePrueba(2), 1), 2);

        PdfSignatureVerifier.Resultado r = verificar(dos);
        assertEquals(2, r.firmas().size());
        assertTrue(r.firmas().stream().allMatch(PdfSignatureVerifier.Firma::valida));
        assertTrue(r.documentoValido());
    }

    @Test
    void unaFirmaConOtraClaveSeRechaza() throws Exception {
        PenkeSigner.Prepared prep = PenkeSigner.prepare(pdfDePrueba(1), solicitud(1));
        byte[] atributos = FirmaDiferida.atributosFirmados(prep.contenido(), cadena);
        byte[] ajena = firmarEnNavegador(atributos, TestPki.keys().getPrivate());

        assertThrows(FirmaDiferida.FirmaInvalida.class, () -> FirmaDiferida.completar(prep.pdf(), cadena, ajena));
    }

    @Test
    void siCambianElPdfPreparadoLaFirmaYaNoVerifica() throws Exception {
        PenkeSigner.Prepared prep = PenkeSigner.prepare(pdfDePrueba(1), solicitud(1));
        byte[] firma = firmarEnNavegador(FirmaDiferida.atributosFirmados(prep.contenido(), cadena),
            titular.keys().getPrivate());

        // Un byte del comentario binario de la cabecera (línea 2): el PDF sigue
        // leyéndose igual, pero ya no son los bytes que se firmaron.
        byte[] alterado = prep.pdf().clone();
        int i = new String(alterado, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf("\n%") + 2;
        assertTrue(i > 2 && i < 40);
        alterado[i] ^= 0x01;

        assertThrows(FirmaDiferida.FirmaInvalida.class, () -> FirmaDiferida.completar(alterado, cadena, firma));
    }

    @Test
    void noSeIncrustaDosVecesNiEnUnPdfSinFirmaPendiente() throws Exception {
        byte[] firmado = firmar(pdfDePrueba(1), 1);
        byte[] firma = new byte[256];

        assertThrows(java.io.IOException.class, () -> FirmaDiferida.completar(firmado, cadena, firma));
        assertThrows(java.io.IOException.class, () -> FirmaDiferida.completar(pdfDePrueba(1), cadena, firma));
    }
}
