package com.nekateklabs.penke.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Calendar;

/**
 * Motor de firma propio de Penke: PAdES (ETSI.CAdES.detached) con PDFBox.
 *
 * El PDF se guarda de forma incremental, así que las firmas que ya tenga el
 * documento (de Penke, FirmaEC u otro software) siguen siendo válidas.
 */
public class PenkeSigner {

    /** Espacio reservado para el CMS (cadena de hasta 3–4 certificados RSA 4096). */
    static final int SIGNATURE_SIZE = 32 * 1024;

    /** Dibuja el contenido del sello dentro de un rectángulo de ancho × alto en puntos. */
    @FunctionalInterface
    public interface StampPainter {
        void paint(PDDocument doc, PDPageContentStream cs, float width, float height) throws IOException;
    }

    /**
     * @param page     página 1-based donde va el sello
     * @param left     esquina inferior izquierda en coordenadas internas del PDF
     * @param painter  null para una firma sin representación visual
     */
    public record Request(
        String signerName, String reason, String location, Calendar signDate,
        int page, float left, float bottom, float width, float height,
        StampPainter painter
    ) {}

    private final CmsSignatureSigner cms;

    public PenkeSigner(CmsSignatureSigner cms) {
        this.cms = cms;
    }

    public byte[] sign(Path document, Request request) throws IOException {
        return sign(java.nio.file.Files.readAllBytes(document), request);
    }

    /** Firma un PDF en memoria; permite encadenar varias firmas incrementales. */
    public byte[] sign(byte[] pdf, Request request) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ETSI_CADES_DETACHED);
            if (request.signerName() != null) signature.setName(request.signerName());
            if (request.reason() != null && !request.reason().isBlank()) signature.setReason(request.reason());
            if (request.location() != null && !request.location().isBlank()) signature.setLocation(request.location());
            signature.setSignDate(request.signDate() != null ? request.signDate() : Calendar.getInstance());

            try (SignatureOptions options = new SignatureOptions()) {
                options.setPreferredSignatureSize(SIGNATURE_SIZE);
                if (request.painter() != null) {
                    int pageIndex = request.page() - 1;
                    if (pageIndex < 0 || pageIndex >= doc.getNumberOfPages()) {
                        throw new IllegalArgumentException("Página " + request.page() + " fuera de rango");
                    }
                    PDRectangle rect = new PDRectangle(
                        request.left(), request.bottom(), request.width(), request.height());
                    options.setVisualSignature(visualTemplate(doc.getPage(pageIndex), rect, request.painter()));
                    options.setPage(pageIndex);
                }
                doc.addSignature(signature, cms, options);
                doc.saveIncremental(out);
            }
            return out.toByteArray();
        }
    }

    /**
     * Documento plantilla de una página con el campo de firma y su apariencia;
     * PDFBox lo fusiona en el documento real al llamar a addSignature.
     */
    private static InputStream visualTemplate(PDPage sourcePage, PDRectangle rect, StampPainter painter)
            throws IOException {
        try (PDDocument template = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(sourcePage.getMediaBox());
            template.addPage(page);

            PDAcroForm acroForm = new PDAcroForm(template);
            template.getDocumentCatalog().setAcroForm(acroForm);
            PDSignatureField field = new PDSignatureField(acroForm);
            acroForm.setSignaturesExist(true);
            acroForm.setAppendOnly(true);
            acroForm.getCOSObject().setDirect(true);
            acroForm.getFields().add(field);

            PDAnnotationWidget widget = field.getWidgets().get(0);
            widget.setRectangle(rect);
            widget.setPrinted(true);

            PDFormXObject form = new PDFormXObject(new PDStream(template));
            form.setResources(new PDResources());
            form.setFormType(1);
            form.setBBox(new PDRectangle(rect.getWidth(), rect.getHeight()));

            PDAppearanceDictionary appearance = new PDAppearanceDictionary();
            appearance.getCOSObject().setDirect(true);
            PDAppearanceStream stream = new PDAppearanceStream(form.getCOSObject());
            appearance.setNormalAppearance(stream);
            widget.setAppearance(appearance);

            try (PDPageContentStream cs = new PDPageContentStream(template, stream)) {
                painter.paint(template, cs, rect.getWidth(), rect.getHeight());
            }

            page.getCOSObject().setItem(COSName.ANNOTS, null);
            page.getAnnotations().add(widget);

            template.save(out);
            return new ByteArrayInputStream(out.toByteArray());
        }
    }
}
