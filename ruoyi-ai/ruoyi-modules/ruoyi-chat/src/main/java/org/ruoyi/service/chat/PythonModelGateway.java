package org.ruoyi.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.ruoyi.common.chat.domain.dto.request.ChatRequest;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Python 模型网关。RuoYi 保留鉴权、历史、附件解析和 SSE，实际模型请求统一由 Python 侧车发出。
 */
@Slf4j
@Service
public class PythonModelGateway {

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final String baseUrl;
    private final OkHttpClient client;

    public PythonModelGateway(FinancialReportAgentProperties properties) {
        this.baseUrl = trimTrailingSlash(properties.getBaseUrl());
        this.client = new OkHttpClient.Builder()
            .connectTimeout(properties.getConnectTimeoutMs(), TimeUnit.MILLISECONDS)
            .readTimeout(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS)
            .writeTimeout(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS)
            .build();
    }

    public void stream(
        String modelName,
        List<ChatMessage> messages,
        boolean thinking,
        int maxOutputTokens,
        double temperature,
        StreamingChatResponseHandler handler
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", modelName);
        payload.put("messages", toOpenAiMessages(messages));
        payload.put("thinking", thinking);
        payload.put("max_tokens", maxOutputTokens);
        payload.put("temperature", temperature);
        Request request = new Request.Builder()
            .url(baseUrl + "/api/model/chat/stream")
            .addHeader("Accept", "text/event-stream")
            .post(RequestBody.create(JsonUtils.toJsonString(payload), JSON))
            .build();
        client.newCall(request).enqueue(new PythonSseCallback(modelName, handler));
    }

    public ChatResponse complete(
        String modelName,
        List<ChatMessage> messages,
        boolean thinking,
        int maxOutputTokens,
        double temperature
    ) {
        return complete(modelName, messages, thinking, maxOutputTokens, temperature, null);
    }

    public ChatResponse complete(
        String modelName, List<ChatMessage> messages, boolean thinking, int maxOutputTokens,
        double temperature, java.time.Duration timeout
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", modelName);
        payload.put("messages", toOpenAiMessages(messages));
        payload.put("thinking", thinking);
        payload.put("max_tokens", maxOutputTokens);
        payload.put("temperature", temperature);
        Request request = new Request.Builder()
            .url(baseUrl + "/api/model/chat")
            .addHeader("Accept", "application/json")
            .post(RequestBody.create(JsonUtils.toJsonString(payload), JSON))
            .build();
        Call call = client.newCall(request);
        if (timeout != null) call.timeout().timeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        try (Response response = call.execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                throw new IllegalStateException(readError(body));
            }
            JsonNode node = JsonUtils.parseObject(body, JsonNode.class);
            if (node == null) {
                throw new IllegalStateException("Python 模型服务返回空响应");
            }
            String content = node.path("content").asText("");
            return buildResponse(
                content,
                node.path("model").asText(modelName),
                node.path("request_id").asText(null),
                node.path("usage")
            );
        } catch (IOException e) {
            throw new IllegalStateException("无法连接 Python 模型服务：" + safeMessage(e), e);
        }
    }

    public void stream(ChatRequest request, List<ChatMessage> messages, StreamingChatResponseHandler handler) {
        stream(
            request.getModel(), messages, Boolean.TRUE.equals(request.getEnableThinking()),
            4096, 0.35, handler
        );
    }

    private List<Map<String, Object>> toOpenAiMessages(List<ChatMessage> messages) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (ChatMessage message : messages) {
            if (message instanceof SystemMessage system) {
                result.add(Map.of("role", "system", "content", system.text()));
            } else if (message instanceof AiMessage assistant) {
                result.add(Map.of("role", "assistant", "content", Objects.toString(assistant.text(), "")));
            } else if (message instanceof UserMessage user) {
                result.add(Map.of("role", "user", "content", toUserContent(user)));
            }
        }
        return result;
    }

    private Object toUserContent(UserMessage user) {
        if (user.hasSingleText()) {
            return user.singleText();
        }
        List<Map<String, Object>> contents = new ArrayList<>();
        user.contents().forEach(content -> {
            if (content instanceof TextContent text) {
                contents.add(Map.of("type", "text", "text", text.text()));
            } else if (content instanceof dev.langchain4j.data.message.ImageContent imageContent) {
                var image = imageContent.image();
                String url = image.url() == null ? null : image.url().toString();
                if (StringUtils.isBlank(url) && StringUtils.isNotBlank(image.base64Data())) {
                    String mime = StringUtils.defaultIfBlank(image.mimeType(), "image/jpeg");
                    url = "data:" + mime + ";base64," + image.base64Data();
                }
                if (StringUtils.isNotBlank(url)) {
                    contents.add(Map.of(
                        "type", "image_url",
                        "image_url", Map.of("url", url, "detail", "high")
                    ));
                }
            } else if (content instanceof dev.langchain4j.data.message.AudioContent audioContent) {
                var audio = audioContent.audio();
                String mime = StringUtils.defaultIfBlank(audio.mimeType(), "audio/mpeg");
                String data = audio.url() == null ? null : audio.url().toString();
                if (StringUtils.isBlank(data) && StringUtils.isNotBlank(audio.base64Data())) {
                    data = "data:" + mime + ";base64," + audio.base64Data();
                }
                if (StringUtils.isNotBlank(data)) {
                    contents.add(Map.of(
                        "type", "input_audio",
                        "input_audio", Map.of("data", data, "format", mediaSubtype(mime, "mp3"))
                    ));
                }
            } else if (content instanceof dev.langchain4j.data.message.VideoContent videoContent) {
                var video = videoContent.video();
                String mime = StringUtils.defaultIfBlank(video.mimeType(), "video/mp4");
                String url = video.url() == null ? null : video.url().toString();
                if (StringUtils.isBlank(url) && StringUtils.isNotBlank(video.base64Data())) {
                    url = "data:" + mime + ";base64," + video.base64Data();
                }
                if (StringUtils.isNotBlank(url)) {
                    contents.add(Map.of(
                        "type", "video_url",
                        "video_url", Map.of("url", url, "fps", 1.0)
                    ));
                }
            }
        });
        return contents.isEmpty() ? "" : contents;
    }

    private final class PythonSseCallback implements Callback {
        private final String requestedModel;
        private final StreamingChatResponseHandler handler;
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private final StringBuilder answer = new StringBuilder();

        private PythonSseCallback(String requestedModel, StreamingChatResponseHandler handler) {
            this.requestedModel = requestedModel;
            this.handler = handler;
        }

        @Override
        public void onFailure(Call call, IOException error) {
            fail(new IllegalStateException("无法连接 Python 模型服务：" + safeMessage(error), error));
        }

        @Override
        public void onResponse(Call call, Response response) {
            try (response; ResponseBody responseBody = response.body()) {
                if (!response.isSuccessful()) {
                    String body = responseBody == null ? "" : responseBody.string();
                    fail(new IllegalStateException(readError(body)));
                    return;
                }
                if (responseBody == null) {
                    fail(new IllegalStateException("Python 模型服务返回空响应"));
                    return;
                }
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    responseBody.byteStream(), StandardCharsets.UTF_8
                ))) {
                    forward(reader);
                }
                if (!finished.get()) {
                    finish(requestedModel, null, null);
                }
            } catch (Exception e) {
                fail(e);
            }
        }

        private void forward(BufferedReader reader) throws IOException {
            String event = "message";
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    if (!data.isEmpty()) {
                        inspect(event, data.toString());
                    }
                    event = "message";
                    data.setLength(0);
                } else if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (!data.isEmpty()) data.append('\n');
                    data.append(line.substring(5).trim());
                }
            }
            if (!data.isEmpty()) inspect(event, data.toString());
        }

        private void inspect(String event, String data) {
            JsonNode node = JsonUtils.parseObject(data, JsonNode.class);
            if (node == null) return;
            if ("token".equals(event)) {
                String content = node.path("content").asText("");
                if (!content.isEmpty()) {
                    answer.append(content);
                    handler.onPartialResponse(content);
                }
            } else if ("reasoning".equals(event)) {
                String content = node.path("content").asText("");
                if (!content.isEmpty()) handler.onPartialThinking(new PartialThinking(content));
            } else if ("error".equals(event)) {
                fail(new IllegalStateException(node.path("message").asText("Python 模型调用失败")));
            } else if ("done".equals(event)) {
                finish(node.path("model").asText(requestedModel), null, node.path("usage"));
            }
        }

        private void finish(String model, String requestId, JsonNode usage) {
            if (finished.compareAndSet(false, true)) {
                handler.onCompleteResponse(buildResponse(answer.toString(), model, requestId, usage));
            }
        }

        private void fail(Throwable error) {
            if (finished.compareAndSet(false, true)) handler.onError(error);
        }
    }

    private static ChatResponse buildResponse(String content, String model, String requestId, JsonNode usage) {
        return ChatResponse.builder()
            .aiMessage(AiMessage.from(Objects.toString(content, "")))
            .id(requestId)
            .modelName(model)
            .tokenUsage(toTokenUsage(usage))
            .finishReason(FinishReason.STOP)
            .build();
    }

    private static TokenUsage toTokenUsage(JsonNode usage) {
        if (usage == null || !usage.isObject()) return null;
        return new TokenUsage(
            integerOrNull(usage, "prompt_tokens"),
            integerOrNull(usage, "completion_tokens"),
            integerOrNull(usage, "total_tokens")
        );
    }

    private static Integer integerOrNull(JsonNode node, String name) {
        return node.has(name) && node.get(name).canConvertToInt() ? node.get(name).asInt() : null;
    }

    private static String readError(String body) {
        try {
            JsonNode node = JsonUtils.parseObject(body, JsonNode.class);
            if (node != null && node.hasNonNull("error")) return node.get("error").asText();
        } catch (RuntimeException ignored) {
        }
        return StringUtils.isBlank(body) ? "Python 模型服务调用失败" : body;
    }

    private static String trimTrailingSlash(String value) {
        String url = Objects.toString(value, "").trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    private static String safeMessage(Throwable error) {
        return StringUtils.defaultIfBlank(error.getMessage(), error.getClass().getSimpleName());
    }

    private static String mediaSubtype(String mimeType, String fallback) {
        int slash = mimeType.indexOf('/');
        String subtype = slash >= 0 && slash + 1 < mimeType.length()
            ? mimeType.substring(slash + 1).toLowerCase()
            : fallback;
        int semicolon = subtype.indexOf(';');
        return semicolon < 0 ? subtype : subtype.substring(0, semicolon);
    }
}
