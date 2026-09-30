package ec.gob.firmadigital.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import ec.gob.firmadigital.api.SigningEngine;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PenkeStampPainterTest {

    static final PDFont REGULAR = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    static final PDFont BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    static final float W = SigningEngine.PENKE.widthPt;
    static final float H = SigningEngine.PENKE.heightPt;
    static final float TEXT_W = W - PenkeStampPainter.BORDER - 2 * PenkeStampPainter.PAD;
    static final float TEXT_W_QR = TEXT_W - (H - 2 * PenkeStampPainter.PAD) - PenkeStampPainter.PAD;
    static final float AVAILABLE = H - 2 * PenkeStampPainter.PAD;

    static final CertProfile EMPRESA = new CertProfile(CertProfile.Tipo.REPRESENTANTE_LEGAL,
        "CHARLIE ALEXANDER CARDENAS TOLEDO", "1712345675", "1999320380001", "NEKATEKLABS S.A.S.", "GERENTE GENERAL");

    private static List<String> textos(List<PenkeStampPainter.Line> lines) {
        return lines.stream().map(PenkeStampPainter.Line::text).toList();
    }

    private static void assertCabe(List<PenkeStampPainter.Line> lines, float textWidth) throws Exception {
        assertTrue(PenkeStampPainter.totalHeight(lines) <= AVAILABLE,
            "El texto no cabe en la altura: " + PenkeStampPainter.totalHeight(lines));
        for (PenkeStampPainter.Line l : lines) {
            float w = l.font().getStringWidth(l.text()) / 1000f * l.size();
            assertTrue(w <= textWidth + 0.01f, "Línea demasiado ancha (" + w + "): " + l.text());
        }
    }

    // ── Perfil del certificado ───────────────────────────────────────────────

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "Representante Legal (EXT), REPRESENTANTE_LEGAL",
        "Persona Natural (EXT),     PERSONA_NATURAL",
        "Miembro de Empresa,        MIEMBRO_EMPRESA",
        "Sello Electrónico,         SELLO_ELECTRONICO",
        "Funcionario Público,       OTRO",
    })
    void tipo_de_certificado_se_clasifica(String texto, CertProfile.Tipo esperado) {
        assertEquals(esperado, CertProfile.tipo(texto));
    }

    @Test
    void cedula_se_enmascara_dejando_4_digitos() {
        assertEquals("******5675", EMPRESA.cedulaEnmascarada());
    }

    @Test
    void campos_nulos_quedan_vacios() {
        CertProfile p = new CertProfile(CertProfile.Tipo.OTRO, null, null, null, null, null);
        assertEquals("", p.razonSocial());
        assertFalse(p.esEmpresa());
    }

    // ── Diseño del sello ─────────────────────────────────────────────────────

    @Test
    void sello_de_empresa_muestra_cargo_razon_social_y_ruc() throws Exception {
        var painter = new PenkeStampPainter(EMPRESA, "30/09/2026 12:44:58 UTC-05:00", null);
        List<PenkeStampPainter.Line> lines = painter.layout(REGULAR, BOLD, TEXT_W, AVAILABLE);

        List<String> t = textos(lines);
        assertTrue(t.contains("GERENTE GENERAL"), t.toString());
        assertTrue(t.contains("NEKATEKLABS S.A.S."), t.toString());
        assertTrue(t.contains("RUC 1999320380001"), t.toString());
        assertTrue(t.stream().noneMatch(s -> s.contains("1712345675")), "El sello de empresa no debe mostrar la cédula");
        assertCabe(lines, TEXT_W);
    }

    @Test
    void sello_de_persona_muestra_cedula_enmascarada() throws Exception {
        CertProfile persona = new CertProfile(CertProfile.Tipo.PERSONA_NATURAL,
            "MARÍA JOSÉ PEÑA", "1712345678", "", "", "");
        var painter = new PenkeStampPainter(persona, "30/09/2026 12:44:58 UTC-05:00", null);
        List<PenkeStampPainter.Line> lines = painter.layout(REGULAR, BOLD, TEXT_W, AVAILABLE);

        List<String> t = textos(lines);
        assertTrue(t.contains("C.I. ******5678"), t.toString());
        assertTrue(t.stream().noneMatch(s -> s.startsWith("RUC")), t.toString());
        assertCabe(lines, TEXT_W);
    }

    @Test
    void sello_de_empresa_con_qr_y_nombres_largos_sigue_cabiendo() throws Exception {
        CertProfile largo = new CertProfile(CertProfile.Tipo.REPRESENTANTE_LEGAL,
            "MARÍA JOSÉ DE LOS ÁNGELES PEÑA VILLAVICENCIO CASTILLO",
            "1712345678", "1790012345001",
            "CORPORACIÓN INDUSTRIAL Y COMERCIAL DEL AUSTRO ECUATORIANO COMPAÑÍA ANÓNIMA",
            "APODERADO GENERAL Y REPRESENTANTE LEGAL SUPLENTE");
        var painter = new PenkeStampPainter(largo, "30/09/2026 12:44:58 UTC-05:00", "https://penke.nekateklabs.com/v/x");
        assertCabe(painter.layout(REGULAR, BOLD, TEXT_W_QR, AVAILABLE), TEXT_W_QR);
    }

    @Test
    void representante_sin_cargo_usa_representante_legal() throws Exception {
        CertProfile sinCargo = new CertProfile(CertProfile.Tipo.REPRESENTANTE_LEGAL,
            "ANA LOPEZ", "", "1790012345001", "ACME S.A.", "");
        var painter = new PenkeStampPainter(sinCargo, "", null);
        assertTrue(textos(painter.layout(REGULAR, BOLD, TEXT_W, AVAILABLE)).contains("REPRESENTANTE LEGAL"));
    }

    @Test
    void procedencia_usa_la_marca_con_tilde() throws Exception {
        var painter = new PenkeStampPainter(EMPRESA, "", null);
        assertTrue(textos(painter.layout(REGULAR, BOLD, TEXT_W, AVAILABLE)).stream()
            .anyMatch(s -> s.contains("Penké")));
    }

    /** Dibuja el sello en una página del tamaño exacto y lee el QR a la resolución dada. */
    private static String leerQr(String payload, int dpi) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(W, H));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                new PenkeStampPainter(EMPRESA, "30/09/2026", payload).paint(doc, cs, W, H);
            }
            BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(0, dpi);
            var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img)));
            return new QRCodeReader().decode(bitmap).getText();
        }
    }

    @Test
    void qr_con_url_se_puede_leer() throws Exception {
        String url = "https://penke.nekateklabs.com/v/Q2hhcmxpZUNhcmRlbmFz";
        assertEquals(url, leerQr(url, 300));
    }

    @Test
    void qr_con_texto_de_empresa_se_puede_leer_a_resolucion_de_impresion() throws Exception {
        String texto = PenkeStampPainter.qrTexto(EMPRESA, "2026-09-30T13:06:00-05:00");
        assertEquals(texto, leerQr(texto, 300));
    }

    @Test
    void texto_del_qr_de_empresa_incluye_datos_y_como_validar() {
        String texto = PenkeStampPainter.qrTexto(EMPRESA, "2026-09-30T13:06:00-05:00");
        assertEquals("""
            FIRMADO POR: CHARLIE ALEXANDER CARDENAS TOLEDO
            GERENTE GENERAL - NEKATEKLABS S.A.S.
            RUC: 1999320380001
            FECHA: 2026-09-30T13:06:00-05:00
            VALIDAR EN: firmadigital.gob.ec""", texto);
    }

    @Test
    void texto_del_qr_de_persona_usa_cedula_enmascarada() {
        CertProfile persona = new CertProfile(CertProfile.Tipo.PERSONA_NATURAL,
            "Ana López", "1712345678", "", "", "");
        String texto = PenkeStampPainter.qrTexto(persona, "2026-09-30T13:06:00-05:00");
        assertTrue(texto.contains("C.I.: ******5678"), texto);
        assertFalse(texto.contains("1712345678"), "El QR no debe exponer la cédula completa");
    }

    // ── Motores ──────────────────────────────────────────────────────────────

    @Test
    void motor_se_resuelve_por_id() {
        assertEquals(SigningEngine.PENKE, SigningEngine.fromId("penke"));
        assertEquals(SigningEngine.FIRMAEC, SigningEngine.fromId("FirmaEC"));
        assertNull(SigningEngine.fromId("otro"));
        assertEquals(110, SigningEngine.FIRMAEC.widthPt);
        assertEquals(36, SigningEngine.FIRMAEC.heightPt);
    }
}
