package org.ruoyi.service.chat.impl.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Tag("dev")
class QianWenChatServiceImplTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void extractionModelDisablesThinkingAndAppliesOutputSettings() throws Exception {
        AtomicReference<String> requestPath = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = ("{\"id\":\"chatcmpl-test\",\"object\":\"chat.completion\","
                + "\"created\":1,\"model\":\"qwen3.5-27b\",\"choices\":[{\"index\":0,"
                + "\"message\":{\"role\":\"assistant\",\"content\":\"[]\"},\"finish_reason\":\"stop\"}],"
                + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();

        try {
            ChatModelVo model = new ChatModelVo();
            model.setApiHost("http://127.0.0.1:" + server.getAddress().getPort());
            model.setApiKey("test-key");
            model.setModelName("qwen3.5-27b");
            QianWenChatServiceImpl service = new QianWenChatServiceImpl(null);

            ChatModel chatModel = service.buildExtractionChatModel(model, Duration.ofSeconds(30), 1536);

            assertEquals("[]", chatModel.chat("extract"));
            assertEquals("/compatible-mode/v1/chat/completions", requestPath.get());
            JsonNode body = OBJECT_MAPPER.readTree(requestBody.get());
            assertEquals(0.0, body.path("temperature").asDouble());
            assertEquals(1536, body.path("max_tokens").asInt());
            assertFalse(body.path("enable_thinking").asBoolean(true));
        } finally {
            server.stop(0);
        }
    }
}
