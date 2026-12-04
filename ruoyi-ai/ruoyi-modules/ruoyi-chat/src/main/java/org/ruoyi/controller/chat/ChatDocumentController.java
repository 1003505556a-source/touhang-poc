package org.ruoyi.controller.chat;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.domain.bo.financialreport.ChatDocumentIntentBo;
import org.ruoyi.domain.vo.chat.ChatSessionVo;
import org.ruoyi.service.chat.IChatSessionService;
import org.ruoyi.service.financialreport.FinancialReportAgentGateway;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.Objects;

/** 聊天窗口通用 PDF/Word 多模态解析入口。 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/chat/documents")
public class ChatDocumentController {

    private final FinancialReportAgentGateway documentGateway;
    private final IChatSessionService chatSessionService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Map<String, Object>> upload(
        @RequestPart("file") MultipartFile file,
        @RequestParam Long sessionId
    ) {
        assertSessionOwner(sessionId, requireUserId());
        return R.ok(documentGateway.upload(file, sessionId));
    }

    @GetMapping("/latest")
    public R<Map<String, Object>> latest(@RequestParam Long sessionId) {
        assertSessionOwner(sessionId, requireUserId());
        return R.ok(documentGateway.latestDocument(sessionId));
    }

    @PostMapping("/intent")
    public R<Map<String, Object>> intent(@Valid @RequestBody ChatDocumentIntentBo bo) {
        assertSessionOwner(bo.getSessionId(), requireUserId());
        return R.ok(documentGateway.classifyIntent(
            bo.getDocumentId(), bo.getSessionId(), bo.getMessage(), bo.getOverride()
        ));
    }

    @DeleteMapping("/{documentId}")
    public R<Void> delete(
        @PathVariable String documentId,
        @RequestParam Long sessionId
    ) {
        assertSessionOwner(sessionId, requireUserId());
        documentGateway.deleteDocument(documentId, sessionId);
        return R.ok();
    }

    private void assertSessionOwner(Long sessionId, Long userId) {
        ChatSessionVo session = chatSessionService.queryById(sessionId);
        if (session == null || !Objects.equals(session.getUserId(), userId)) {
            throw new ServiceException("会话不存在或无权访问");
        }
    }

    private Long requireUserId() {
        Long userId = LoginHelper.getUserId();
        if (userId == null) {
            throw new ServiceException("请先登录后再上传文档");
        }
        return userId;
    }
}
