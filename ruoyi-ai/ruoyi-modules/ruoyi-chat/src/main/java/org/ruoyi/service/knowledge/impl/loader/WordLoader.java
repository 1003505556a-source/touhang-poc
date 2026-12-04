package org.ruoyi.service.knowledge.impl.loader;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.DocumentSplitConfig;
import org.ruoyi.service.knowledge.TextSplitter;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.util.List;

@Component
@AllArgsConstructor
@Slf4j
public class WordLoader implements ResourceLoader {
    private final TextSplitter textSplitter;
    private final OfficeEmbeddedImageExtractor officeImageExtractor;

    @Override
    public String getContent(InputStream inputStream) {
        byte[] bytes;
        String text;
        try {
            bytes = inputStream.readAllBytes();
            InputStream buffered = new java.io.BufferedInputStream(new ByteArrayInputStream(bytes));
            Document document = new ApacheTikaDocumentParser().parse(buffered);
            text = document.text();
        } catch (Exception e) {
            log.warn("Word正文解析失败", e);
            throw new RuntimeException("Word正文解析失败：文档可能已损坏、加密或格式不受支持", e);
        }

        // 图片识别是增强能力，模型未配置、密钥失效或单张图片格式异常时，
        // 不能丢掉已经成功提取的 Word 正文。
        try {
            return text + officeImageExtractor.extractWordImages(bytes);
        } catch (Exception e) {
            log.warn("Word内嵌图片视觉识别失败，已保留正文，reason={}", e.getMessage(), e);
            return text;
        }
    }

    @Override
    public List<String> getChunkList(String content, DocumentSplitConfig config) {
        return textSplitter.split(content, config);
    }

}
