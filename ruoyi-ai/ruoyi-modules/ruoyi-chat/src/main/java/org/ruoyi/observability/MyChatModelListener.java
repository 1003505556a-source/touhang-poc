package org.ruoyi.observability;

import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import lombok.extern.slf4j.Slf4j;

/**
 * 自定义的 ChatModelListener 的监听器。
 * 它监听 ChatModel 的请求、响应和错误事件。
 *
 * @author evo
 */
@Slf4j
public class MyChatModelListener implements ChatModelListener {

    @Override
    public void onRequest(ChatModelRequestContext requestContext) {
        ChatRequest request = requestContext.chatRequest();
        int messageCount = request.messages() == null ? 0 : request.messages().size();
        long approximateChars = request.messages() == null ? 0 : request.messages().stream()
            .mapToLong(message -> message == null ? 0 : message.toString().length())
            .sum();
        log.info("【ChatModel请求】模型提供商: {}, 消息数: {}, 估算字符数: {}",
            requestContext.modelProvider(), messageCount, approximateChars);
    }

    @Override
    public void onResponse(ChatModelResponseContext responseContext) {
        ChatResponse response = responseContext.chatResponse();
        int outputChars = response == null || response.aiMessage() == null || response.aiMessage().text() == null
            ? 0 : response.aiMessage().text().length();
        log.info("【ChatModel响应】模型提供商: {}, 输出字符数: {}",
            responseContext.modelProvider(), outputChars);
    }

    @Override
    public void onError(ChatModelErrorContext errorContext) {
        Throwable root = rootCause(errorContext.error());
        log.error("【ChatModel错误】模型提供商: {}, 根因: {}: {}",
            errorContext.modelProvider(), root.getClass().getName(), root.getMessage());
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}
