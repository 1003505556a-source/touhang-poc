package org.ruoyi.service.embed.impl;



import dev.langchain4j.community.model.zhipu.ZhipuAiEmbeddingModel;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.enums.ModalityType;
import org.ruoyi.service.embed.BaseEmbedModelService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * @Author:yang
 * @Date:
 * @Description: 智谱AI嵌入模型
 */
@Component("zhipu")
@org.springframework.context.annotation.Scope("prototype")
public class ZhipuAiEmbeddingProvider implements BaseEmbedModelService {
    protected ChatModelVo chatModelVo;

    @Override
    public void configure(ChatModelVo config) {
        validateConfig(config);
        this.chatModelVo = config;
    }

    /**
     * 智谱旧版鉴权 SDK 会直接按英文句点拆分 API Key。占位值或格式错误时，
     * 原实现会抛出难以理解的 ArrayIndexOutOfBoundsException；在模型创建阶段
     * 提前校验，向知识库解析任务返回可操作的配置提示。
     */
    private void validateConfig(ChatModelVo config) {
        if (config == null) {
            throw new ServiceException("智谱嵌入模型配置不存在，请在模型管理中完成配置");
        }
        String apiKey = StringUtils.trim(config.getApiKey());
        if (StringUtils.isBlank(apiKey)
            || "sk_xx".equalsIgnoreCase(apiKey)
            || "xx".equalsIgnoreCase(apiKey)
            || apiKey.startsWith("替换为")) {
            throw new ServiceException("智谱嵌入模型 API Key 尚未配置，请在模型管理中填写有效 Key");
        }
        String[] parts = apiKey.split("\\.", -1);
        if (parts.length != 2 || StringUtils.isBlank(parts[0]) || StringUtils.isBlank(parts[1])) {
            throw new ServiceException("智谱嵌入模型 API Key 格式无效，应为 id.secret 两段式 Key");
        }
        if (StringUtils.isBlank(config.getApiHost())) {
            throw new ServiceException("智谱嵌入模型 API 地址未配置");
        }
        if (StringUtils.isBlank(config.getModelName())) {
            throw new ServiceException("智谱嵌入模型名称未配置");
        }
        if (config.getModelDimension() == null || config.getModelDimension() <= 0) {
            throw new ServiceException("智谱嵌入模型向量维度未正确配置");
        }
    }

    @Override
    public Set<ModalityType> getSupportedModalities() {
        return Set.of(ModalityType.TEXT);
    }

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> textSegments) {
        EmbeddingModel model = ZhipuAiEmbeddingModel.builder()
            .baseUrl(chatModelVo.getApiHost())
            .apiKey(chatModelVo.getApiKey())
            .model(chatModelVo.getModelName())
            .dimensions(chatModelVo.getModelDimension())
            .build();

        return model.embedAll(textSegments);
    }
}
