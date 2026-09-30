package ec.gob.firmadigital.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Sello de texto provisional del motor Penke (Fase 1): firmante, fecha y
 * procedencia. La Fase 2 lo reemplaza por el sello con QR y datos de empresa.
 */
public class BasicStampPainter implements PenkeSigner.StampPainter {

    private static final float PADDING = 2.5f;
    private static final float LABEL_SIZE = 4.5f;
    private static final float NAME_SIZE = 7f;
    private static final float DETAIL_SIZE = 4.5f;

    private final String signerName;
    private final String dateLine;

    public BasicStampPainter(String signerName, String dateLine) {
        this.signerName = signerName != null ? signerName : "";
        this.dateLine = dateLine != null ? dateLine : "";
    }

    @Override
    public void paint(PDDocument doc, PDPageContentStream cs, float width, float height) throws IOException {
        PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        float textWidth = width - 2 * PADDING;

        List<String> nameLines = wrap(safe(bold, signerName.toUpperCase()), bold, NAME_SIZE, textWidth, 2);

        float y = height - PADDING - LABEL_SIZE;
        y = line(cs, regular, LABEL_SIZE, safe(regular, "Firmado electrónicamente por:"), y);
        y -= 1f;
        for (String l : nameLines) y = line(cs, bold, NAME_SIZE, l, y);
        y -= 0.5f;
        y = line(cs, regular, DETAIL_SIZE, safe(regular, dateLine), y);
        line(cs, regular, DETAIL_SIZE, "Firmado mediante Penke", y);
    }

    private static float line(PDPageContentStream cs, PDFont font, float size, String text, float y)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(PADDING, y);
        cs.showText(text);
        cs.endText();
        return y - size * 1.15f;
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
