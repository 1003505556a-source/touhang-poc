package org.ruoyi.controller.financialreport;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.common.mybatis.core.page.PageQuery;
import org.ruoyi.common.mybatis.core.page.TableDataInfo;
import org.ruoyi.domain.vo.financialreport.FinancialReportResultVo;
import org.ruoyi.service.financialreport.FinancialReportAgentGateway;
import org.ruoyi.service.financialreport.FinancialReportResultService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台业务管理——财报分析结果管理。
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/business/financial-report")
public class FinancialReportResultController {

    private final FinancialReportResultService resultService;
    private final FinancialReportAgentGateway gateway;

    @SaCheckPermission("business:financial-report:list")
    @GetMapping("/list")
    public TableDataInfo<FinancialReportResultVo> list(
        String companyName,
        String reportPeriod,
        PageQuery pageQuery
    ) {
        return resultService.page(companyName, reportPeriod, pageQuery);
    }

    @SaCheckPermission("business:financial-report:query")
    @GetMapping("/{id}")
    public R<FinancialReportResultVo> get(@NotNull @PathVariable Long id) {
        return R.ok(resultService.get(id));
    }

    @SaCheckPermission("business:financial-report:remove")
    @DeleteMapping("/{ids}")
    public R<Void> delete(@NotEmpty @PathVariable Long[] ids) {
        resultService.delete(List.of(ids));
        return R.ok();
    }

    @SaCheckPermission("business:financial-report:download")
    @GetMapping("/{id}/download/md")
    public ResponseEntity<byte[]> downloadMarkdown(@PathVariable Long id) {
        FinancialReportResultVo result = resultService.get(id);
        byte[] body = result.getReportContent().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, attachmentName(result, ".md"))
            .contentType(MediaType.parseMediaType("text/markdown; charset=utf-8"))
            .body(body);
    }

    @SaCheckPermission("business:financial-report:download")
    @GetMapping("/{id}/download/pdf")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable Long id) {
        FinancialReportResultVo result = resultService.get(id);
        FinancialReportAgentGateway.ReportDownload report = gateway.downloadPdf(result.getReportId());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, attachmentName(result, ".pdf"))
            .contentType(MediaType.parseMediaType(report.contentType()))
            .body(report.body());
    }

    private String attachmentName(FinancialReportResultVo result, String suffix) {
        String company = sanitizeFileName(result.getCompanyName());
        String period = sanitizeFileName(result.getReportPeriod());
        String encoded = java.net.URLEncoder.encode(
            company + "-" + period + "-财报分析报告" + suffix,
            java.nio.charset.StandardCharsets.UTF_8
        ).replace("+", "%20");
        return "attachment; filename*=UTF-8''" + encoded;
    }

    private String sanitizeFileName(String value) {
        if (value == null || value.isBlank()) {
            return "财报分析";
        }
        return value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }
}
