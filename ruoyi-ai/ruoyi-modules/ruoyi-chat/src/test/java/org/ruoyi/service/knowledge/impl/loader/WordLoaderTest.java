package org.ruoyi.service.knowledge.impl.loader;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.service.knowledge.TextSplitter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
@Tag("dev")
class WordLoaderTest {

    @Test
    void keepsBodyTextWhenEmbeddedImageRecognitionFails() throws Exception {
        byte[] documentBytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("营业收入为100万元");
            document.write(output);
            documentBytes = output.toByteArray();
        }

        OfficeEmbeddedImageExtractor imageExtractor = new OfficeEmbeddedImageExtractor(null) {
            @Override
            public String extractWordImages(byte[] officeBytes) {
                throw new IllegalStateException("视觉模型密钥无效");
            }
        };
        TextSplitter textSplitter = (content, config) -> java.util.List.of(content);
        WordLoader loader = new WordLoader(textSplitter, imageExtractor);

        String content = loader.getContent(new ByteArrayInputStream(documentBytes));

        assertThat(content).contains("营业收入为100万元");
    }
}
