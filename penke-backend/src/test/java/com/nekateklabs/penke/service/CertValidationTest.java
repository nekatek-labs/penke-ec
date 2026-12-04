package com.nekateklabs.penke.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Datos del titular, validación de certificados y verificación de PDFs firmados. */
class CertValidationTest {

    static TestPki pki;
    static TestPki.Titular rep;

    @TempDir
    Path tmp;

    @BeforeAll
    static void preparar() throws Exception {
        pki = new TestPki();
        rep = pki.representanteLegal();
    }

    // ── Datos del titular ────────────────────────────────────────────────────

    @Test
    void lee_los_campos_ecuatorianos_del_representante_legal() {
        CertProfile p = CertProfile.from(rep.cert());
        assertEquals(CertProfile.Tipo.REPRESENTANTE_LEGAL, p.tipo());
        assertEquals("CHARLIE ALEXANDER CARDENAS TOLEDO", p.nombre());
        assertEquals("1712345675", p.cedula());
        assertEquals("NEKATEKLABS S.A.S.", p.razonSocial());
        assertEquals("1999320380001", p.ruc());
        assertEquals("GERENTE GENERAL", p.cargo());
        assertTrue(p.esEmpresa());
    }

    @Test
    void sin_politica_deduce_el_tipo_por_los_campos() throws Exception {
        var persona = pki.titular("ANA LOPEZ", Map.of(1, "1712345678", 2, "ANA", 3, "LOPEZ"), null,
            TestPki.daysFromNow(-1), TestPki.daysFromNow(30));
        CertProfile p = CertProfile.from(persona.cert());
        assertEquals(CertProfile.Tipo.PERSONA_NATURAL, p.tipo());
        assertEquals("ANA LOPEZ", p.nombre());
        assertFalse(p.esEmpresa());
    }

    @Test
    void sin_extensiones_usa_el_common_name() throws Exception {
        var otro = pki.titular("JUAN PEREZ", Map.of(), null, TestPki.daysFromNow(-1), TestPki.daysFromNow(30));
        CertProfile p = CertProfile.from(otro.cert());
        assertEquals("JUAN PEREZ", p.nombre());
        assertEquals(CertProfile.Tipo.OTRO, p.tipo());
    }

    @Test
    void los_valores_de_relleno_se_ignoran() throws Exception {
        var t = pki.titular("X", Map.of(2, "ANA", 3, "LOPEZ", 5, "."), null, TestPki.daysFromNow(-1), TestPki.daysFromNow(30));
        assertEquals("", CertProfile.from(t.cert()).cargo(), "Security Data usa \".\" para campos vacíos");
    }

    // ── Validación ───────────────────────────────────────────────────────────

    @Test
    void certificado_de_la_ca_confiable_es_valido() {
        var r = CertValidator.validar(rep.cert(), List.of(pki.ca), new Date(), false, pki.anclas());
        assertEquals(CertValidator.Estado.VALIDO, r.estado());
    }

    @Test
    void certificado_de_una_ca_no_acreditada_no_es_confiable() {
        var r = CertValidator.validar(rep.cert(), List.of(pki.ca), new Date(), false);
        assertEquals(CertValidator.Estado.NO_CONFIABLE, r.estado());
    }

    @Test
    void certificado_caducado_se_rechaza() throws Exception {
        var viejo = pki.titular("VIEJO", Map.of(), null, TestPki.daysFromNow(-60), TestPki.daysFromNow(-30));
        assertEquals(CertValidator.Estado.CADUCADO,
            CertValidator.validar(viejo.cert(), List.of(), new Date(), false, pki.anclas()).estado());
        assertEquals(CertValidator.Estado.VALIDO,
            CertValidator.validar(viejo.cert(), List.of(), TestPki.daysFromNow(-45), false, pki.anclas()).estado(),
            "Una firma hecha mientras el certificado estaba vigente sigue siendo válida");
    }

    @Test
    void sin_ocsp_ni_crl_la_revocacion_queda_desconocida() {
        var r = CertValidator.validar(rep.cert(), List.of(pki.ca), new Date(), true, pki.anclas());
        assertEquals(CertValidator.Estado.REVOCACION_DESCONOCIDA, r.estado());
    }

    @Test
    void las_ca_ecuatorianas_se_cargan() {
        assertTrue(CertValidator.RAICES.size() >= 60, "Raíces y subordinadas: " + CertValidator.RAICES.size());
    }

    // ── Verificación de PDFs ─────────────────────────────────────────────────

    private Path pdfFirmado() throws Exception {
        Path original = tmp.resolve("original.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(original.toFile());
        }
        byte[] firmado = new PenkeSigner(new CmsSignatureSigner(rep.keys().getPrivate(), new Certificate[]{ rep.cert(), pki.ca }))
            .sign(original, new PenkeSigner.Request("CHARLIE", "Aprobado", "Loja", Calendar.getInstance(),
                1, 0, 0, 0, 0, null));
        Path out = tmp.resolve("firmado.pdf");
        Files.write(out, firmado);
        return out;
    }

    @Test
    void pdf_firmado_por_ca_confiable_es_valido() throws Exception {
        var r = PdfSignatureVerifier.verificar(pdfFirmado(), pki.anclas());
        assertEquals(1, r.firmas().size());
        var f = r.firmas().get(0);
        assertTrue(f.integra());
        assertTrue(f.valida(), f.aviso());
        assertEquals("CHARLIE ALEXANDER CARDENAS TOLEDO", f.titular().nombre());
        assertEquals("PRUEBA S.A.", f.entidad());
        assertEquals("Aprobado", f.razon());
        assertFalse(f.selloTiempo(), "Sin TSA externa se reporta selloTiempo=false");
        assertTrue(r.sinCambiosPosteriores());
        assertTrue(r.documentoValido());
    }

    @Test
    void pdf_firmado_por_ca_no_acreditada_es_invalido() throws Exception {
        var f = PdfSignatureVerifier.verificar(pdfFirmado()).firmas().get(0);
        assertTrue(f.integra(), "El contenido no cambió");
        assertFalse(f.valida());
        assertFalse(f.aviso().isEmpty());
    }

    @Test
    void pdf_alterado_despues_de_firmar_se_detecta() throws Exception {
        Path pdf = pdfFirmado();
        byte[] bytes = Files.readAllBytes(pdf);
        // Cambia un byte dentro del contenido firmado (el encabezado %PDF-1.x)
        bytes[5] = (byte) (bytes[5] == '4' ? '5' : '4');
        Files.write(pdf, bytes);
        var r = PdfSignatureVerifier.verificar(pdf, pki.anclas());
        assertFalse(r.firmas().get(0).integra());
        assertFalse(r.documentoValido());
    }

    @Test
    void contenido_agregado_sin_firmar_invalida_el_documento() throws Exception {
        Path pdf = pdfFirmado();
        Files.write(pdf, "\n1 0 obj\n<< >>\nendobj\n".getBytes(), java.nio.file.StandardOpenOption.APPEND);
        var r = PdfSignatureVerifier.verificar(pdf, pki.anclas());
        assertTrue(r.firmas().get(0).valida(), "La firma en sí sigue intacta");
        assertFalse(r.sinCambiosPosteriores(), "Se detectan bytes no blancos tras el ByteRange");
        assertFalse(r.documentoValido(), "Pero el documento cambió después de firmarse");
    }
}
