package org.ruoyi.service.knowledge.impl.loader;

import cn.hutool.core.exceptions.UtilException;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import lombok.RequiredArgsConstructor;
import org.ruoyi.service.knowledge.DocumentSplitConfig;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.TextSplitter;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

@Component
@RequiredArgsConstructor
public class PowerPointLoader implements ResourceLoader {
    private final TextSplitter textSplitter;
    private final OfficeEmbeddedImageExtractor officeImageExtractor;

    @Override
    public String getContent(InputStream inputStream) {
        try {
            byte[] bytes = inputStream.readAllBytes();
            InputStream buffered = new BufferedInputStream(new ByteArrayInputStream(bytes));
            Document document = new ApacheTikaDocumentParser().parse(buffered);
            return document.text() + officeImageExtractor.extractPowerPointImages(bytes);
        } catch (Exception e) {
            throw new UtilException("PowerPoint内容解析失败", e);
        }
    }

    @Override
    public List<String> getChunkList(String content, DocumentSplitConfig config) {
        return textSplitter.split(content, config);
    }
}
