package com.nekateklabs.penke.deteccion;

import com.nekateklabs.penke.deteccion.DetectorFirmas.Analisis;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Caja;
import com.nekateklabs.penke.deteccion.DetectorFirmas.Candidato;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VistaPreviaTest {

    @TempDir
    Path tmp;

    private Path acta() throws Exception {
        Path p = tmp.resolve("acta.pdf");
        try (PDDocument doc = DetectorFirmasTest.documento(cs -> {
            DetectorFirmasTest.linea(cs, 80, 250, 200);
            DetectorFirmasTest.linea(cs, 345, 515, 200);
            DetectorFirmasTest.texto(cs, 110, 185, 10, "Ing. Juan Pérez");
            DetectorFirmasTest.texto(cs, 380, 185, 10, "Lcda. Ana Torres");
        })) {
            doc.save(p.toFile());
        }
        return p;
    }

    private static BufferedImage leer(VistaPrevia.Imagen img) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(img.png()));
    }

    /** Cuenta píxeles con tinta (claramente no blancos) dentro de un rectángulo de la imagen. */
    private static int tinta(BufferedImage img, Rectangle r) {
        int n = 0;
        for (int x = Math.max(0, r.x); x < Math.min(img.getWidth(), r.x + r.width); x++)
            for (int y = Math.max(0, r.y); y < Math.min(img.getHeight(), r.y + r.height); y++) {
                int rgb = img.getRGB(x, y);
                int lum = ((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF);
                if (lum < 380) n++;   // el sello de muestra va al 85 % de opacidad
            }
        return n;
    }

    @Test
    void pinta_el_sello_de_muestra_en_cada_candidato_sin_tocar_el_archivo() throws Exception {
        Path pdf = acta();
        byte[] antes = Files.readAllBytes(pdf);
        Analisis a = DetectorFirmas.analizar(pdf);
        assertEquals(2, a.candidatos().size());

        VistaPrevia.Imagen img = VistaPrevia.candidatos(pdf, 1, a.candidatos(), a.recomendado(), null, 100);
        BufferedImage png = leer(img);
        assertEquals(Math.round(PDRectangle.A4.getWidth() * 100 / 72), png.getWidth(), 1);
        assertEquals(img.ancho(), png.getWidth());

        PDPage page;
        try (PDDocument doc = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) { page = doc.getPage(0); }
        for (Candidato c : a.candidatos()) {
            Rectangle r = VistaPrevia.enImagen(VistaPrevia.transformacion(page, 100 / 72f), c.sello());
            // Zona del QR (lado izquierdo del sello, lejos del número): debe haber tinta del sello de muestra
            Rectangle qr = new Rectangle(r.x + r.width / 8, r.y + r.height / 3, r.width / 5, r.height / 2);
            assertTrue(tinta(png, qr) > qr.width * qr.height / 5, "Sello de muestra en el candidato " + c.id());
        }
        assertArrayEquals(antes, Files.readAllBytes(pdf), "La vista previa no modifica el PDF");
    }

    @Test
    void los_lugares_donde_no_cabe_se_marcan_sin_sello() throws Exception {
        Path pdf = acta();
        Caja sello = new Caja(380, 600, 94, 31);
        VistaPrevia.Marca marca = new VistaPrevia.Marca("1", 1, sello, "NO_CABE", sello, false);
        BufferedImage png = leer(VistaPrevia.generar(pdf, 1, List.of(marca), null, 100));

        PDPage page;
        try (PDDocument doc = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) { page = doc.getPage(0); }
        Rectangle r = VistaPrevia.enImagen(VistaPrevia.transformacion(page, 100 / 72f), sello);
        Rectangle interior = new Rectangle(r.x + r.width / 3, r.y + r.height / 3, r.width / 3, r.height / 3);
        assertEquals(0, tinta(png, interior), "Sin sello de muestra dentro");
        // Borde rojo punteado en el lado inferior: buena parte del trazo es roja
        int rojos = 0;
        for (int x = r.x + 4; x < r.x + r.width - 4; x++) {
            int rgb = png.getRGB(x, r.y + r.height);
            if (((rgb >> 16) & 0xFF) > 150 && ((rgb >> 8) & 0xFF) < 120) rojos++;
        }
        assertTrue(rojos > (r.width - 8) / 3, "Borde rojo punteado: " + rojos + " de " + (r.width - 8));
    }

    @Test
    void pagina_girada_ubica_las_marcas_donde_las_dibuja_el_renderizador() {
        PDPage page = new PDPage(PDRectangle.A4);
        page.setRotation(90);
        float k = 1f;
        // Esquina inferior izquierda de la página: tras girar 90° a la derecha queda arriba a la izquierda
        Rectangle r = VistaPrevia.enImagen(VistaPrevia.transformacion(page, k), new Caja(0, 0, 100, 50));
        assertEquals(new Rectangle(0, 0, 50, 100), r);
        page.setRotation(0);
        Rectangle s = VistaPrevia.enImagen(VistaPrevia.transformacion(page, k), new Caja(0, 0, 100, 50));
        assertEquals(Math.round(PDRectangle.A4.getHeight()) - 50, s.y);
    }

    @Test
    void pagina_fuera_de_rango() throws Exception {
        Path pdf = acta();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> VistaPrevia.generar(pdf, 5, List.of(), null, 100));
        assertTrue(e.getMessage().contains("1"), e.getMessage());
    }

    @Test
    void la_resolucion_se_limita() throws Exception {
        Path pdf = acta();
        int ancho = VistaPrevia.generar(pdf, 1, List.of(), null, 5000).ancho();
        assertEquals(Math.round(PDRectangle.A4.getWidth() * VistaPrevia.DPI_MAX / 72), ancho, 1);
        assertTrue(Arrays.stream(new int[]{ancho}).allMatch(w -> w < 2000));
    }
}
