package org.ruoyi.controller.chat;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.domain.bo.financialreport.FinancialReportAnalyzeBo;
import org.ruoyi.domain.vo.chat.ChatSessionVo;
import org.ruoyi.service.chat.IChatSessionService;
import org.ruoyi.service.financialreport.FinancialReportAgentGateway;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.Objects;

/**
 * RuoYi 客户端 AI 财报分析入口。
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/financial-report")
public class FinancialReportController {

    private final FinancialReportAgentGateway gateway;
    private final IChatSessionService chatSessionService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Map<String, Object>> upload(
        @RequestPart("file") MultipartFile file,
        @RequestParam Long sessionId
    ) {
        Long userId = requireUserId();
        assertSessionOwner(sessionId, userId);
        return R.ok(gateway.upload(file, sessionId));
    }

    @GetMapping("/latest-upload")
    public R<Map<String, Object>> latestUpload(@RequestParam Long sessionId) {
        Long userId = requireUserId();
        assertSessionOwner(sessionId, userId);
        return R.ok(gateway.latestUpload(sessionId));
    }

    @PostMapping(value = "/analyze/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyze(@Valid @RequestBody FinancialReportAnalyzeBo bo) {
        Long userId = requireUserId();
        assertSessionOwner(bo.getSessionId(), userId);
        gateway.assertDocumentSession(bo.getUploadId(), bo.getSessionId());
        return gateway.analyze(bo, userId);
    }

    @GetMapping("/reports/{reportId}/download")
    public ResponseEntity<byte[]> download(@PathVariable String reportId) {
        requireUserId();
        FinancialReportAgentGateway.ReportDownload report = gateway.download(reportId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, report.contentDisposition())
            .contentType(MediaType.parseMediaType(report.contentType()))
            .body(report.body());
    }

    @GetMapping("/reports/{reportId}/download/pdf")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable String reportId) {
        requireUserId();
        FinancialReportAgentGateway.ReportDownload report = gateway.downloadPdf(reportId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, report.contentDisposition())
            .contentType(MediaType.parseMediaType(report.contentType()))
            .body(report.body());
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
            throw new ServiceException("请先登录后再使用 AI 财报分析");
        }
        return userId;
    }
}
