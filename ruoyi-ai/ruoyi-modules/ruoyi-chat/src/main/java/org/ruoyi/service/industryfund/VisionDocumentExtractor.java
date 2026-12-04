package org.ruoyi.service.industryfund;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class VisionDocumentExtractor {
    private final ConfigService configService;
    private final IChatModelService chatModelService;

    public String extract(byte[] bytes, String mimeType) {
        return requestVision(bytes, mimeType,
            "请完整提取图片中的中英文文字、表格、金额、日期和股权比例。保留原有结构，只输出提取结果，不要解释。");
    }

    /** 为普通聊天提供图片描述；最终回答仍由聊天框当前选择的模型生成。 */
    public String describe(byte[] bytes, String mimeType, String userQuestion) {
        String question = StringUtils.defaultIfBlank(userQuestion, "请说明图片内容");
        return requestVision(bytes, mimeType,
            "请详细描述这张图片的画面、界面、对象和可见文字，并提供足够信息让另一个文本模型回答用户问题。"
                + "用户问题：" + question + "。只输出客观识别结果，不要代替最终模型回答。");
    }

    private String requestVision(byte[] bytes, String mimeType, String prompt) {
        String modelName = configService.getConfigValue("industry.fund.visionModel");
        if (StringUtils.isBlank(modelName)) {
            throw new ServiceException("检测到扫描件或图片，请先配置 industry.fund.visionModel");
        }
        ChatModelVo model = chatModelService.selectModelByName(modelName);
        if (model == null) throw new ServiceException("视觉模型不存在或已停用: " + modelName);
        String dataUrl = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
        Map<String, Object> payload = Map.of(
            "model", model.getModelName(), "temperature", 0,
            "messages", List.of(Map.of("role", "user", "content", List.of(
                Map.of("type", "text", "text", prompt),
                Map.of("type", "image_url", "image_url", Map.of("url", dataUrl))))));
        String endpoint = endpoint(model);
        OkHttpClient client = new OkHttpClient.Builder().callTimeout(Duration.ofMinutes(3)).build();
        Request request = new Request.Builder().url(endpoint)
            .header("Authorization", "Bearer " + model.getApiKey())
            .post(RequestBody.create(JsonUtils.toJsonString(payload), MediaType.get("application/json; charset=utf-8"))).build();
        try (Response response = client.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) throw new ServiceException("视觉模型调用失败: HTTP " + response.code() + " " + StringUtils.substring(body, 0, 300));
            JsonNode content = JsonUtils.getObjectMapper().readTree(body).path("choices").path(0).path("message").path("content");
            if (content.isTextual()) return content.asText();
            if (content.isArray()) {
                StringBuilder result = new StringBuilder();
                for (JsonNode item : content) if (item.path("text").isTextual()) result.append(item.path("text").asText()).append('\n');
                return result.toString();
            }
            throw new ServiceException("视觉模型未返回文本");
        } catch (ServiceException e) { throw e; }
        catch (Exception e) { throw new ServiceException("视觉模型调用异常", e); }
    }

    String endpoint(ChatModelVo model) {
        String baseUrl = model.getApiHost();
        if (StringUtils.isBlank(baseUrl)) throw new ServiceException("视觉模型未配置 API 地址");
        String url = StringUtils.removeEnd(baseUrl.trim(), "/");
        if (url.endsWith("/chat/completions")) return url;
        if ("qianwen".equalsIgnoreCase(model.getProviderCode())) {
            if (url.endsWith("/compatible-mode/v1")) return url + "/chat/completions";
            if (url.endsWith("/compatible-mode")) return url + "/v1/chat/completions";
            return url + "/compatible-mode/v1/chat/completions";
        }
        return url + (url.endsWith("/v1") ? "" : "/v1") + "/chat/completions";
    }
}
