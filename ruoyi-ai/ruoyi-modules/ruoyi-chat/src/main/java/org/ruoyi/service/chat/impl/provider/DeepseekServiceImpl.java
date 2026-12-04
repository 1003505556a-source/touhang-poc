package org.ruoyi.service.chat.impl.provider;


import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.chat.ChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.dto.request.ChatRequest;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.enums.ChatModeType;
import org.ruoyi.observability.ChatModelListenerProvider;
import org.ruoyi.observability.MyChatModelListener;
import org.ruoyi.service.chat.AbstractChatService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.time.Duration;


/**
 * Deepseek服务调用
 *
 * @author xiaoen
 * @date 2026/3/17
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DeepseekServiceImpl implements AbstractChatService {

    @Override
    public StreamingChatModel buildStreamingChatModel(ChatModelVo chatModelVo, ChatRequest chatRequest) {
        return OpenAiStreamingChatModel.builder()
            .baseUrl(chatModelVo.getApiHost())
            .apiKey(chatModelVo.getApiKey())
            .modelName(chatModelVo.getModelName())
            .timeout(Duration.ofMinutes(30))
            .listeners(List.of(new MyChatModelListener()))
            .returnThinking(chatRequest.getEnableThinking())
            .build();
    }

    @Override
    public ChatModel buildExtractionChatModel(ChatModelVo model, Duration timeout, int maxOutputTokens) {
        return OpenAiChatModel.builder().baseUrl(model.getApiHost()).apiKey(model.getApiKey())
            .modelName(model.getModelName()).timeout(timeout).temperature(0.0).maxTokens(maxOutputTokens)
            .maxRetries(1).build();
    }

    @Override
    public StreamingChatModel buildExtractionStreamingChatModel(
        ChatModelVo model,
        ChatRequest request,
        Duration timeout,
        int maxOutputTokens
    ) {
        return OpenAiStreamingChatModel.builder()
            .baseUrl(model.getApiHost())
            .apiKey(model.getApiKey())
            .modelName(model.getModelName())
            .timeout(timeout)
            .temperature(0.0)
            .maxTokens(maxOutputTokens)
            .listeners(List.of(new MyChatModelListener()))
            .returnThinking(request.getEnableThinking())
            .build();
    }


    @Override
    public String getProviderName() {
        return ChatModeType.DEEP_SEEK.getCode();
    }

}
