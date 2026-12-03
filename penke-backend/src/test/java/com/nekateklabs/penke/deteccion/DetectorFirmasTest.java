package com.nekateklabs.penke.deteccion;

import com.nekateklabs.penke.deteccion.DetectorFirmas.Analisis;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Caja;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Candidato;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Tipo;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DetectorFirmasTest {

    static final PDType1Font HELV = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    interface Dibujo { void en(PDPageContentStream cs) throws IOException; }

    static PDDocument documento(Dibujo... paginas) throws IOException {
        PDDocument doc = new PDDocument();
        for (Dibujo d : paginas) {
            PDPage p = new PDPage(PDRectangle.A4);
            doc.addPage(p);
            try (PDPageContentStream cs = new PDPageContentStream(doc, p)) { d.en(cs); }
        }
        return doc;
    }

    static void texto(PDPageContentStream cs, float x, float y, float size, String t) throws IOException {
        cs.beginText();
        cs.setFont(HELV, size);
        cs.newLineAtOffset(x, y);
        cs.showText(t);
        cs.endText();
    }

    static void linea(PDPageContentStream cs, float x0, float x1, float y) throws IOException {
        cs.setLineWidth(0.8f);
        cs.moveTo(x0, y);
        cs.lineTo(x1, y);
        cs.stroke();
    }

    static Analisis analizar(PDDocument doc) throws IOException {
        try (doc) { return DetectorFirmas.analizar(doc, 1.0); }
    }

    static Rect r(Caja c) { return Rect.conTamano(c.left(), c.bottom(), c.width(), c.height()); }

    // ---------------------------------------------------------------------------------------

    @Test
    void acta_con_dos_lineas_de_firma() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 72, 500, 11, "En constancia de lo actuado firman las partes.");
            linea(cs, 80, 250, 200);
            linea(cs, 345, 515, 200);
            texto(cs, 110, 185, 10, "Ing. Juan Pérez");
            texto(cs, 110, 172, 10, "Gerente General");
            texto(cs, 380, 185, 10, "Lcda. Ana Torres");
            texto(cs, 380, 172, 10, "Contadora");
        }));

        List<Candidato> lineas = a.candidatos().stream().filter(c -> c.tipo() == Tipo.LINEA).toList();
        assertEquals(2, lineas.size(), a.toString());
        Candidato juan = lineas.get(0);
        assertEquals(1, juan.id(), "Se numeran de izquierda a derecha");
        assertTrue(juan.motivo().contains("Juan Pérez"), juan.motivo());
        assertEquals(1.0, juan.escala());
        assertEquals("BIEN", juan.calidad());
        Rect s = r(juan.sello());
        assertTrue(s.y0() >= 200 && s.y0() <= 206, "El sello se apoya sobre la línea: " + s);
        assertEquals(165, s.cx(), 2, "Centrado sobre la línea");
        assertTrue(r(lineas.get(1).sello()).x0() > 300);
        assertNotNull(a.recomendado());
    }

    @Test
    void espacio_estrecho_reduce_la_escala() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 40, 245, 10, "Texto de un párrafo largo que ocupa todo el ancho de la página por encima de la firma.");
            linea(cs, 200, 400, 200);
            texto(cs, 260, 185, 10, "María López");
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.tipo() == Tipo.LINEA).findFirst().orElseThrow();
        assertTrue(c.escala() < 0.75 && c.escala() >= 0.4, "escala " + c.escala());
        assertEquals("QR_PEQUENO", c.calidad());
        assertTrue(r(c.sello()).y1() < 243, "No tapa el párrafo de arriba: " + c.sello());
    }

    @Test
    void campo_de_firma_vacio_es_el_recomendado() throws Exception {
        PDDocument doc = documento(cs -> {
            linea(cs, 300, 500, 400);
            texto(cs, 350, 385, 10, "Firma del cliente");
        });
        PDAcroForm form = new PDAcroForm(doc);
        doc.getDocumentCatalog().setAcroForm(form);
        PDSignatureField campo = new PDSignatureField(form);
        campo.setPartialName("FirmaGerente");
        PDAnnotationWidget w = campo.getWidgets().get(0);
        w.setRectangle(new PDRectangle(100, 100, 120, 40));
        w.setPage(doc.getPage(0));
        doc.getPage(0).getAnnotations().add(w);
        form.getFields().add(campo);

        Analisis a = analizar(doc);
        Candidato c = a.candidatos().stream().filter(x -> x.tipo() == Tipo.CAMPO_FIRMA).findFirst().orElseThrow();
        assertEquals(0.7, c.escala(), 1e-9, "min(120/170, 40/56) redondeado hacia abajo");
        assertTrue(c.motivo().contains("FirmaGerente"));
        assertEquals(c.id(), a.recomendado());
        assertTrue(r(c.espacioLibre()).contiene(r(c.sello())));
    }

    @Test
    void raya_de_guiones_bajos_junto_a_firma() throws Exception {
        Analisis a = analizar(documento(cs -> texto(cs, 80, 300, 11, "Firma: ______________________________")));
        assertEquals(1, a.candidatos().size(), a.toString());
        Candidato c = a.candidatos().get(0);
        assertEquals(Tipo.LINEA, c.tipo());
        assertTrue(c.motivo().contains("Firma:"), c.motivo());
        assertTrue(c.confianza() >= 0.8);
        assertTrue(r(c.sello()).y0() >= 300, "Sobre la raya");
    }

    @Test
    void tabla_de_firmas_con_rotulos() throws Exception {
        Analisis a = analizar(documento(cs -> {
            cs.setLineWidth(0.8f);
            cs.addRect(60, 100, 240, 80);
            cs.addRect(300, 100, 240, 80);
            cs.stroke();
            texto(cs, 66, 168, 10, "Elaborado por:");
            texto(cs, 306, 168, 10, "Aprobado por:");
        }));
        assertEquals(2, a.candidatos().size(), a.toString());
        Rect celda1 = Rect.conTamano(60, 100, 240, 80), celda2 = Rect.conTamano(300, 100, 240, 80);
        Rect s1 = r(a.candidatos().get(0).sello()), s2 = r(a.candidatos().get(1).sello());
        assertTrue(celda1.contiene(s1), "Dentro de su celda: " + s1);
        assertTrue(celda2.contiene(s2), "Dentro de su celda: " + s2);
        assertTrue(s1.y1() < 166, "Debajo del rótulo, sin taparlo: " + s1);
        assertTrue(a.candidatos().stream().noneMatch(c -> c.tipo() == Tipo.LINEA), "Los bordes no son líneas de firma");
    }

    @Test
    void atentamente_deja_el_espacio_debajo() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 72, 400, 11, "Atentamente,");
            texto(cs, 72, 320, 11, "Carlos Ruiz");
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.motivo().contains("Atentamente")).findFirst().orElseThrow();
        Rect s = r(c.sello());
        assertTrue(s.y1() < 398 && s.y0() > 330, "Entre el saludo y el nombre: " + s);
    }

    @Test
    void subrayados_y_reglas_no_son_firmas() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 220, 700, 18, "CONTRATO");
            linea(cs, 220, 220 + HELV.getStringWidth("CONTRATO") / 1000 * 18, 697);
            linea(cs, 40, 555, 650);
            texto(cs, 72, 600, 11, "Cláusula primera: el objeto del presente contrato es la prestación de servicios.");
        }));
        assertTrue(a.candidatos().isEmpty(), a.toString());
        assertNull(a.recomendado());
        assertFalse(a.avisos().isEmpty());
    }

    @Test
    void pagina_escaneada_se_avisa() throws Exception {
        PDDocument doc = new PDDocument();
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        PDImageXObject img = LosslessFactory.createFromImage(doc, new BufferedImage(60, 85, BufferedImage.TYPE_INT_RGB));
        try (PDPageContentStream cs = new PDPageContentStream(doc, p)) {
            cs.drawImage(img, 0, 0, 595, 842);
        }
        Analisis a = analizar(doc);
        assertTrue(a.detallePaginas().get(0).escaneada());
        assertTrue(a.candidatos().isEmpty());
        assertTrue(a.avisos().stream().anyMatch(s -> s.contains("escaneada")));
    }

    @Test
    void palabras_clave_reconocidas() {
        for (String s : List.of("Firma:", "FIRMA DEL CLIENTE", "Elaborado por:", "C.I.: 1712345678", "Cédula", "El Contratista"))
            assertTrue(DetectorFirmas.CLAVE.matcher(DetectorFirmas.normalizar(s)).matches(), s);
        for (String s : List.of("Cinco firmas", "Rucio", "Firmamento"))
            assertFalse(DetectorFirmas.CLAVE.matcher(DetectorFirmas.normalizar(s)).matches(), s);
    }

    @Test
    void dos_rayas_en_el_mismo_renglon_son_dos_lineas() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 100, 300, 10, "______________________");
            texto(cs, 340, 300, 10, "______________________");
            texto(cs, 130, 312, 10, "1712345675");          // número escrito sobre la primera raya
            texto(cs, 120, 285, 10, "Cédula de ciudadanía");
            texto(cs, 400, 285, 10, "Firma");
        }));
        List<Candidato> lineas = a.candidatos().stream().filter(c -> c.tipo() == Tipo.LINEA).toList();
        assertEquals(1, lineas.size(), "La raya con el número encima es un campo, no una firma: " + a);
        assertTrue(r(lineas.get(0).sello()).x0() > 300, "Es la raya de «Firma»");
        assertTrue(lineas.get(0).motivo().contains("Firma"));
    }

    @Test
    void firma_en_lista_apretada_va_a_la_derecha_de_la_raya() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 80, 340, 11, "Nombres y apellidos: CARDENAS TOLEDO");
            texto(cs, 80, 322, 11, "Cédula de ciudadanía: 1712345675");
            texto(cs, 80, 304, 11, "Firma: ______________________________");
            texto(cs, 80, 270, 11, "Nombres y apellidos: MARQUEZ MALDONADO");
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.tipo() == Tipo.LINEA).findFirst().orElseThrow();
        assertNotEquals("NO_CABE", c.calidad());
        assertTrue(r(c.sello()).x0() > 240, "A la derecha de la raya: " + c.sello());
        assertTrue(c.motivo().contains("derecha"), c.motivo());
    }

    @Test
    void linea_sin_espacio_se_informa_como_no_cabe() throws Exception {
        Analisis a = analizar(documento(cs -> {
            for (int y = 420; y >= 200; y -= 14) {
                if (y == 308) continue;
                texto(cs, 40, y, 10, "Texto de un párrafo largo que ocupa todo el ancho de la página, renglón tras renglón.");
            }
            texto(cs, 40, 308, 10, "Firma del cliente: ____________________________ y el resto del renglón ocupado.......");
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.tipo() == Tipo.LINEA).findFirst().orElseThrow();
        assertEquals("NO_CABE", c.calidad());
        assertNull(a.recomendado(), "Un lugar donde no cabe no se recomienda");
    }

    @Test
    void cedula_o_ruc_solos_no_son_lugar_de_firma() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 72, 500, 11, "Representante legal");
            texto(cs, 72, 486, 11, "RUC: 1999320380001");
            texto(cs, 72, 300, 11, "C.I.: 1712345678");
        }));
        assertTrue(a.candidatos().isEmpty(), a.toString());
    }

    @Test
    void atentamente_no_salta_encima_si_abajo_esta_ocupado() throws Exception {
        PDDocument doc = new PDDocument();
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        PDImageXObject img = LosslessFactory.createFromImage(doc, new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB));
        try (PDPageContentStream cs = new PDPageContentStream(doc, p)) {
            texto(cs, 72, 400, 11, "Atentamente,");
            cs.drawImage(img, 60, 300, 480, 94);   // firma ya puesta debajo
        }
        Analisis a = analizar(doc);
        assertTrue(a.candidatos().stream().noneMatch(c -> c.motivo().contains("Atentamente")), a.toString());
    }

    @Test
    void carta_sin_hueco_busca_el_lugar_libre_mas_cercano() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 72, 400, 11, "Atentamente,");
            texto(cs, 72, 386, 11, "Charlie Alexander Cárdenas Toledo");
            texto(cs, 72, 372, 11, "Magíster en Ciencias de la Computación");
            texto(cs, 72, 358, 11, "correo@ejemplo.com");
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.motivo().contains("Atentamente")).findFirst().orElseThrow();
        assertNotEquals("NO_CABE", c.calidad());
        Rect s = r(c.sello());
        assertTrue(s.y1() < 398, "No sube por encima del saludo: " + s);
        assertTrue(s.y0() > 180, "Se queda cerca del bloque: " + s);
    }

    /** Tabla de 3 columnas: encabezado de 14 pt, fila vacía de {@code alto} pt y fila de cargos. */
    static Dibujo tablaDeFirmas(float alto, boolean centrados) {
        return cs -> {
            float y2 = 486 - alto, y3 = y2 - 18;
            cs.setLineWidth(0.6f);
            for (float y : new float[]{500, 486, y2, y3}) { cs.moveTo(50, y); cs.lineTo(545, y); }
            for (float x : new float[]{50, 215, 380, 545}) { cs.moveTo(x, 500); cs.lineTo(x, y3); }
            cs.stroke();
            String[] rotulos = {"Elaborado por: Mgs. Ana Pérez", "Revisado por: Mgs. Luis Mora", "Aprobado por: Mgs. Rosa Díaz"};
            float[] celdas = {50, 215, 380};
            for (int i = 0; i < 3; i++) {
                float ancho = HELV.getStringWidth(rotulos[i]) / 1000 * 8;
                texto(cs, centrados ? celdas[i] + (165 - ancho) / 2 : celdas[i] + 5, 490, 8, rotulos[i]);
            }
        };
    }

    @Test
    void celda_baja_achica_el_sello_dentro_de_la_celda() throws Exception {
        Analisis a = analizar(documento(tablaDeFirmas(28, false)));
        assertEquals(3, a.candidatos().size(), a.toString());
        for (Candidato c : a.candidatos()) {
            assertNotEquals("NO_CABE", c.calidad(), c.toString());
            assertTrue(c.escala() < 0.5, "Reducido para entrar en 28 pt: " + c.escala());
            Rect s = r(c.sello());
            assertTrue(s.y0() >= 458 && s.y1() <= 486, "Dentro de la fila vacía: " + s);
        }
        // Rótulos alineados a la izquierda de su celda: el sello también
        Candidato primero = a.candidatos().get(0);
        assertEquals(DetectorFirmas.Alineacion.INICIO, primero.alineacion());
        assertEquals(55, primero.sello().left(), 2);
    }

    @Test
    void celda_con_rotulo_centrado_centra_el_sello() throws Exception {
        Analisis a = analizar(documento(tablaDeFirmas(70, true)));
        assertEquals(3, a.candidatos().size(), a.toString());
        float[] centros = {132.5f, 297.5f, 462.5f};
        for (int i = 0; i < 3; i++) {
            Candidato c = a.candidatos().get(i);
            assertEquals(DetectorFirmas.Alineacion.CENTRADO, c.alineacion(), c.toString());
            assertEquals(centros[i], r(c.sello()).cx(), 2, "Centrado en su celda: " + c);
            assertEquals("BIEN", c.calidad());
        }
    }

    @Test
    void celda_demasiado_baja_avisa_que_no_cabe_sin_salir_de_la_tabla() throws Exception {
        Analisis a = analizar(documento(tablaDeFirmas(18, false)));
        assertEquals(3, a.candidatos().size(), a.toString());
        for (Candidato c : a.candidatos()) {
            assertEquals("NO_CABE", c.calidad(), c.toString());
            assertTrue(r(c.sello()).y0() > 430, "No se va debajo de la tabla: " + c);
        }
        assertNull(a.recomendado());
    }

    @Test
    void linea_con_nombre_centrado_lleva_el_sello_centrado() throws Exception {
        Analisis a = analizar(documento(cs -> {
            linea(cs, 200, 400, 300);
            float w = HELV.getStringWidth("Ing. Juan Pérez") / 1000 * 10;
            texto(cs, 300 - w / 2, 285, 10, "Ing. Juan Pérez");
        }));
        Candidato c = a.candidatos().get(0);
        assertEquals(DetectorFirmas.Alineacion.CENTRADO, c.alineacion());
        assertEquals(300, r(c.sello()).cx(), 2);
    }

    @Test
    void linea_con_nombre_a_la_izquierda_lleva_el_sello_al_inicio() throws Exception {
        Analisis a = analizar(documento(cs -> {
            linea(cs, 72, 300, 300);
            texto(cs, 72, 285, 10, "Charlie Alexander Cárdenas Toledo");
            texto(cs, 72, 272, 10, "Representante legal");
        }));
        Candidato c = a.candidatos().get(0);
        assertEquals(DetectorFirmas.Alineacion.INICIO, c.alineacion());
        assertEquals(72, c.sello().left(), 1);
    }

    @Test
    void cierre_centrado_lleva_el_sello_centrado() throws Exception {
        Analisis a = analizar(documento(cs -> {
            texto(cs, 72, 600, 11, "Texto del documento alineado al margen izquierdo de la página, de lado a lado.....");
            for (String[] l : new String[][]{{"Atentamente,", "400"}, {"Ana Lucía Torres", "320"}, {"Directora", "306"}}) {
                float w = HELV.getStringWidth(l[0]) / 1000 * 11;
                texto(cs, 297.6f - w / 2, Float.parseFloat(l[1]), 11, l[0]);
            }
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.motivo().contains("Atentamente")).findFirst().orElseThrow();
        assertEquals(DetectorFirmas.Alineacion.CENTRADO, c.alineacion(), c.toString());
        assertEquals(297.6, r(c.sello()).cx(), 3);
    }

    @Test
    void espacio_corto_achica_el_sello_en_su_lugar_en_vez_de_correrlo() throws Exception {
        Analisis a = analizar(documento(cs -> {
            linea(cs, 200, 400, 300);
            float w = HELV.getStringWidth("María López") / 1000 * 10;
            texto(cs, 300 - w / 2, 285, 10, "María López");
            texto(cs, 200, 330, 10, "Texto corto");   // ocupa la izquierda encima de la línea
        }));
        Candidato c = a.candidatos().stream().filter(x -> x.tipo() == Tipo.LINEA).findFirst().orElseThrow();
        assertEquals(300, r(c.sello()).cx(), 6, "Sigue centrado sobre la línea: " + c);
        assertEquals(DetectorFirmas.Alineacion.CENTRADO, c.alineacion());
        assertEquals(302, c.sello().bottom(), 6, "Sigue apoyado en la línea: " + c);
        assertTrue(c.escala() < 1.0, "Se achica en vez de correrse: " + c.escala());
    }

    @Test
    void calidad_segun_escala() {
        assertEquals("BIEN", DetectorFirmas.calidad(0.75));
        assertEquals("QR_PEQUENO", DetectorFirmas.calidad(0.5));
        assertEquals("QR_MUY_PEQUENO", DetectorFirmas.calidad(0.45));
    }
}