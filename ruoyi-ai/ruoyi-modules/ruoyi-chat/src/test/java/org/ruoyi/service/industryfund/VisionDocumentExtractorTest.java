package org.ruoyi.service.industryfund;

import org.junit.jupiter.api.Test;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class VisionDocumentExtractorTest {
    private final VisionDocumentExtractor extractor = new VisionDocumentExtractor(mock(), mock());

    @Test
    void usesDashScopeCompatibleEndpointForQianWen() {
        ChatModelVo model = new ChatModelVo();
        model.setProviderCode("qianwen");
        model.setApiHost("https://dashscope.aliyuncs.com");

        assertEquals(
            "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
            extractor.endpoint(model)
        );
    }

    @Test
    void keepsCompleteChatCompletionsEndpoint() {
        ChatModelVo model = new ChatModelVo();
        model.setProviderCode("custom");
        model.setApiHost("https://example.test/openai/v1/chat/completions");

        assertEquals("https://example.test/openai/v1/chat/completions", extractor.endpoint(model));
    }
}
