package org.ruoyi.common.chat.domain.dto.request;

import lombok.Data;

/** 当前聊天消息携带的非图片文件。 */
@Data
public class ChatFileInput {

    private String name;

    private String mimeType;

    /** 不含 data URL 前缀的 Base64 内容。 */
    private String base64Data;
}
