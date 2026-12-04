package org.ruoyi.common.chat.domain.dto.request;

import lombok.Data;

/**
 * 当前聊天消息携带的图片。
 *
 * <p>图片只参与本轮模型调用，不写入聊天历史；base64Data 不包含 data URL 前缀。</p>
 */
@Data
public class ChatImageInput {

    /** 原始文件名，仅用于校验和日志摘要。 */
    private String name;

    /** 图片 MIME 类型，例如 image/png。 */
    private String mimeType;

    /** 不含 data:image/...;base64, 前缀的 Base64 内容。 */
    private String base64Data;
}
