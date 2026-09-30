package com.nekateklabs.penke.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import com.nekateklabs.penke.api.StampGeometry;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Sello del motor Penke: borde, QR y los datos del
 * titular. Si el certificado es de empresa muestra cargo, razón social y RUC.
 * El texto se reduce hasta caber en el recuadro; con qrPayload se dibuja un QR
 * vectorial a la izquierda.
 */
public class PenkeStampPainter implements PenkeSigner.StampPainter {

    static final Color TINTA = new Color(0x0F172A);
    static final Color TEXTO = new Color(0x334155);
    static final Color TENUE = new Color(0x64748B);
    static final Color BORDE = new Color(0xCBD5E1);
    static final Color AZUL  = new Color(0x2563EB);

    static final float BORDER = 0.6f;
    static final float PAD = 3f;
    static final float LEADING = 1.18f;
    static final float MIN_SCALE = 0.7f;

    private final CertProfile perfil;
    private final String fecha;
    private final String qrPayload;

    /** @param qrPayload contenido del QR, o null para un sello solo de texto */
    public PenkeStampPainter(CertProfile perfil, String fecha, String qrPayload) {
        this.perfil = perfil;
        this.fecha = fecha != null ? fecha : "";
        this.qrPayload = qrPayload;
    }

    /**
     * Contenido del QR mientras no exista la página de verificación: los datos
     * del sello en texto, legibles sin conexión. Se mantiene corto para que el
     * QR tenga módulos lo más grandes posible.
     */
    public static String qrTexto(CertProfile perfil, String fechaIso) {
        StringBuilder sb = new StringBuilder("FIRMADO POR: ").append(perfil.nombre().toUpperCase());
        if (perfil.esEmpresa()) {
            sb.append('\n');
            if (!perfil.cargo().isEmpty()) sb.append(perfil.cargo().toUpperCase()).append(" - ");
            sb.append(perfil.razonSocial().toUpperCase());
            if (!perfil.ruc().isEmpty()) sb.append("\nRUC: ").append(perfil.ruc());
        } else if (!perfil.cedula().isEmpty()) {
            sb.append("\nC.I.: ").append(perfil.cedulaEnmascarada());
        }
        if (fechaIso != null && !fechaIso.isEmpty()) sb.append("\nFECHA: ").append(fechaIso);
        sb.append("\nVALIDAR EN: firmadigital.gob.ec");
        return sb.toString();
    }

    /** Una línea ya partida y medida. */
    record Line(String text, PDFont font, float size, Color color, float gapBefore) {}

    /** Estilo de un bloque antes de partirlo en líneas. */
    private record Block(String text, boolean bold, float size, Color color, int maxLines, float gapBefore) {}

    @Override
    public void paint(PDDocument doc, PDPageContentStream cs, float width, float height) throws IOException {
        // El sello se diseña en su geometría base y se escala de forma uniforme:
        // así se ve igual en cualquier tamaño que elija el usuario.
        float s = Math.min(width / StampGeometry.WIDTH_PT, height / StampGeometry.HEIGHT_PT);
        cs.saveGraphicsState();
        cs.transform(Matrix.getScaleInstance(s, s));
        paintBase(cs, StampGeometry.WIDTH_PT, StampGeometry.HEIGHT_PT);
        cs.restoreGraphicsState();
    }

    private void paintBase(PDPageContentStream cs, float width, float height) throws IOException {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

        // Solo el borde; el interior queda transparente para dejar ver el documento
        cs.setStrokingColor(BORDE);
        cs.setLineWidth(BORDER);
        cs.addRect(BORDER / 2, BORDER / 2, width - BORDER, height - BORDER);
        cs.stroke();

        float x = BORDER + PAD;
        if (qrPayload != null && !qrPayload.isBlank()) {
            float side = height - 2 * PAD;
            drawQr(cs, qrPayload, x, PAD, side);
            x += side + PAD;
        }
        float textWidth = width - x - PAD;
        float available = height - 2 * PAD;

        List<Line> lines = layout(regular, bold, textWidth, available);
        float total = totalHeight(lines);
        // Centrado vertical; y es la línea base de cada renglón
        float y = PAD + (available + total) / 2f;
        for (Line l : lines) {
            y -= l.gapBefore() + l.size();
            cs.beginText();
            cs.setNonStrokingColor(l.color());
            cs.setFont(l.font(), l.size());
            cs.newLineAtOffset(x, y);
            cs.showText(l.text());
            cs.endText();
            y -= l.size() * (LEADING - 1f);
        }
    }

    /** Parte los bloques en líneas, reduciendo la escala hasta que el total quepa en la altura. */
    List<Line> layout(PDFont regular, PDFont bold, float textWidth, float available) throws IOException {
        List<Line> lines = List.of();
        for (float scale = 1f; scale >= MIN_SCALE - 1e-3f; scale -= 0.05f) {
            lines = build(regular, bold, textWidth, scale);
            if (totalHeight(lines) <= available) break;
        }
        return lines;
    }

    private List<Line> build(PDFont regular, PDFont bold, float textWidth, float scale) throws IOException {
        List<Line> out = new ArrayList<>();
        for (Block b : blocks()) {
            PDFont font = b.bold() ? bold : regular;
            float size = b.size() * scale;
            List<String> parts = wrap(safe(font, b.text()), font, size, textWidth, b.maxLines());
            for (int i = 0; i < parts.size(); i++) {
                out.add(new Line(parts.get(i), font, size, b.color(), i == 0 ? b.gapBefore() * scale : 0f));
            }
        }
        return out;
    }

    private List<Block> blocks() {
        List<Block> b = new ArrayList<>();
        b.add(new Block("FIRMADO ELECTRÓNICAMENTE POR", false, 4.2f, TENUE, 1, 0f));
        b.add(new Block(perfil.nombre().toUpperCase(), true, 7f, TINTA, 2, 0.8f));
        if (perfil.esEmpresa()) {
            String cargo = !perfil.cargo().isEmpty() ? perfil.cargo()
                : perfil.tipo() == CertProfile.Tipo.REPRESENTANTE_LEGAL ? "REPRESENTANTE LEGAL" : "";
            if (!cargo.isEmpty()) b.add(new Block(cargo.toUpperCase(), false, 4.8f, TEXTO, 1, 0.8f));
            b.add(new Block(perfil.razonSocial().toUpperCase(), true, 5.4f, TINTA, 2, cargo.isEmpty() ? 0.8f : 0.2f));
            if (!perfil.ruc().isEmpty()) b.add(new Block("RUC " + perfil.ruc(), false, 4.8f, TEXTO, 1, 0.2f));
        } else if (!perfil.cedula().isEmpty()) {
            b.add(new Block("C.I. " + perfil.cedulaEnmascarada(), false, 4.8f, TEXTO, 1, 0.8f));
        }
        if (!fecha.isEmpty()) b.add(new Block(fecha, false, 4.5f, TEXTO, 1, 0.8f));
        b.add(new Block("Firmado con Penké · Verificable en FirmaEC", false, 4.2f, AZUL, 1, 0.8f));
        return b;
    }

    static float totalHeight(List<Line> lines) {
        float h = 0;
        for (Line l : lines) h += l.gapBefore() + l.size() * LEADING;
        return h;
    }

    /** QR vectorial (un rectángulo por módulo), corrección M y 2 módulos de margen. */
    static void drawQr(PDPageContentStream cs, String payload, float x, float y, float side) throws IOException {
        BitMatrix m;
        try {
            m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, Map.of(
                EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN, 2,
                EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name()));
        } catch (WriterException e) {
            throw new IOException("No se pudo generar el QR: " + e.getMessage(), e);
        }
        float module = side / m.getWidth();
        cs.setNonStrokingColor(TINTA);
        for (int row = 0; row < m.getHeight(); row++) {
            for (int col = 0; col < m.getWidth(); col++) {
                if (!m.get(col, row)) continue;
                // Las filas del QR van de arriba hacia abajo; el PDF crece hacia arriba
                cs.addRect(x + col * module, y + side - (row + 1) * module, module, module);
            }
        }
        cs.fill();
    }

    /** Parte el texto en líneas que caben en maxWidth; la última se recorta con "...". */
    static List<String> wrap(String text, PDFont font, float size, float maxWidth, int maxLines)
            throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (width(font, size, candidate) <= maxWidth || current.length() == 0) {
                current = new StringBuilder(candidate);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
            }
        }
        if (current.length() > 0) lines.add(current.toString());

        if (lines.size() > maxLines) {
            List<String> cut = new ArrayList<>(lines.subList(0, maxLines));
            cut.set(maxLines - 1, cut.get(maxLines - 1) + " " + String.join(" ", lines.subList(maxLines, lines.size())));
            lines = cut;
        }
        String last = lines.isEmpty() ? "" : lines.get(lines.size() - 1);
        if (width(font, size, last) > maxWidth) {
            String ellipsis = "...";
            while (!last.isEmpty() && width(font, size, last + ellipsis) > maxWidth) {
                last = last.substring(0, last.length() - 1);
            }
            lines.set(lines.size() - 1, last.trim() + ellipsis);
        }
        return lines;
    }

    private static float width(PDFont font, float size, String text) throws IOException {
        return font.getStringWidth(text) / 1000f * size;
    }

    /** Reemplaza los caracteres que la fuente estándar (WinAnsi) no puede codificar. */
    static String safe(PDFont font, String text) {
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                sb.append(ch);
            } catch (Exception e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }
}
