package org.ruoyi.service.chat.impl.provider;


import dev.langchain4j.community.model.dashscope.QwenChatModel;
import dev.langchain4j.community.model.dashscope.QwenStreamingChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.dto.request.ChatRequest;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.enums.ChatModeType;
import org.ruoyi.observability.ChatModelListenerProvider;
import org.ruoyi.observability.MyChatModelListener;
import org.ruoyi.service.chat.AbstractChatService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;


/**
 * qianWenAI服务调用
 *
 * @author ageerle@163.com
 * @date 2025/12/13
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class QianWenChatServiceImpl implements AbstractChatService {

    private static final Duration QWEN_35_TIMEOUT = Duration.ofMinutes(5);

    private final ChatModelListenerProvider listenerProvider;

    @Override
    public StreamingChatModel buildStreamingChatModel(ChatModelVo chatModelVo,ChatRequest chatRequest) {
        if (usesCompatibleApi(chatModelVo) || isPythonGateway(chatModelVo)) {
            return OpenAiStreamingChatModel.builder()
                .baseUrl(compatibleBaseUrl(chatModelVo.getApiHost()))
                .apiKey(chatModelVo.getApiKey())
                .modelName(chatModelVo.getModelName())
                .timeout(QWEN_35_TIMEOUT)
                .listeners(List.of(new MyChatModelListener()))
                .returnThinking(chatRequest.getEnableThinking())
                .build();
        }
        return QwenStreamingChatModel.builder()
                .apiKey(chatModelVo.getApiKey())
                .modelName(chatModelVo.getModelName())
                .listeners(List.of(new MyChatModelListener()))
                .build();
    }

    @Override
    public ChatModel buildChatModel(ChatModelVo chatModelVo) {
        if (usesCompatibleApi(chatModelVo) || isPythonGateway(chatModelVo)) {
            return OpenAiChatModel.builder()
                .baseUrl(compatibleBaseUrl(chatModelVo.getApiHost()))
                .apiKey(chatModelVo.getApiKey())
                .modelName(chatModelVo.getModelName())
                .timeout(QWEN_35_TIMEOUT)
                .maxRetries(1)
                .build();
        }
        return QwenChatModel.builder()
            .apiKey(chatModelVo.getApiKey())
            .modelName(chatModelVo.getModelName())
            .build();
    }

    @Override
    public String getProviderName() {
        return ChatModeType.QIAN_WEN.getCode();
    }

    private boolean usesCompatibleApi(ChatModelVo model) {
        return model.getModelName() != null
            && model.getModelName().toLowerCase(java.util.Locale.ROOT).startsWith("qwen3.5");
    }

    private boolean isPythonGateway(ChatModelVo model) {
        return model.getApiHost() != null
            && (model.getApiHost().contains("127.0.0.1:8000") || model.getApiHost().contains("localhost:8000"));
    }

    private String compatibleBaseUrl(String apiHost) {
        if (apiHost == null || apiHost.isBlank()) {
            throw new IllegalArgumentException("通义千问请求地址(apiHost)不能为空");
        }
        String host = apiHost.endsWith("/") ? apiHost.substring(0, apiHost.length() - 1) : apiHost;
        if (host.contains("127.0.0.1:8000") || host.contains("localhost:8000")) return host;
        if (host.endsWith("/compatible-mode/v1")) return host;
        if (host.endsWith("/compatible-mode")) return host + "/v1";
        return host + "/compatible-mode/v1";
    }

}
