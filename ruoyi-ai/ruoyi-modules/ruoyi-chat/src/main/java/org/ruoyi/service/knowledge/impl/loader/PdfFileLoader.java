package org.ruoyi.service.knowledge.impl.loader;

import lombok.AllArgsConstructor;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.ruoyi.service.industryfund.VisionDocumentExtractor;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.DocumentSplitConfig;
import org.ruoyi.service.knowledge.TextSplitter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.util.List;

@Component
@AllArgsConstructor
public class PdfFileLoader implements ResourceLoader {
    private final TextSplitter characterTextSplitter;
    private final VisionDocumentExtractor visionExtractor;

    @Override
    public String getContent(InputStream inputStream) {
        PDDocument document = null;
        try {
            document = Loader.loadPDF(new RandomAccessReadBuffer(inputStream));
            PDFTextStripper textStripper = new PDFTextStripper();
            PDFRenderer renderer = new PDFRenderer(document);
            StringBuilder content = new StringBuilder();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                textStripper.setStartPage(page);
                textStripper.setEndPage(page);
                String pageText = textStripper.getText(document).trim();
                content.append("[Page ").append(page).append("]\n");
                if (pageText.length() >= 20) {
                    content.append(pageText);
                } else if (hasImage(document, page - 1)) {
                    ByteArrayOutputStream image = new ByteArrayOutputStream();
                    ImageIO.write(renderer.renderImageWithDPI(page - 1, 150), "jpg", image);
                    content.append(visionExtractor.extract(image.toByteArray(), "image/jpeg"));
                }
                content.append("\n\n");
            }
            return content.toString();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private boolean hasImage(PDDocument document, int pageIndex) throws IOException {
        var resources = document.getPage(pageIndex).getResources();
        if (resources == null) return false;
        for (var name : resources.getXObjectNames()) {
            if (resources.getXObject(name) instanceof PDImageXObject) return true;
        }
        return false;
    }

    @Override
    public List<String> getChunkList(String content, DocumentSplitConfig config) {
        return characterTextSplitter.split(content, config);
    }
}
