package org.ruoyi.service.knowledge.impl.loader;

import lombok.RequiredArgsConstructor;
import org.ruoyi.service.industryfund.VisionDocumentExtractor;
import org.ruoyi.service.knowledge.DocumentSplitConfig;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.TextSplitter;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ImageVisionLoader implements ResourceLoader {
    private final TextSplitter textSplitter;
    private final VisionDocumentExtractor visionExtractor;
    @Override public String getContent(InputStream inputStream) {
        try {
            byte[] bytes = inputStream.readAllBytes();
            return visionExtractor.extract(bytes, detectMime(bytes));
        }
        catch (Exception e) { throw new RuntimeException("图片文字识别失败", e); }
    }
    @Override public List<String> getChunkList(String content, DocumentSplitConfig config) { return textSplitter.split(content, config); }
    private String detectMime(byte[] data) {
        if (data.length >= 8 && data[0] == (byte) 0x89 && data[1] == 0x50 && data[2] == 0x4e && data[3] == 0x47) return "image/png";
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
            && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') return "image/webp";
        return "image/jpeg";
    }
}
