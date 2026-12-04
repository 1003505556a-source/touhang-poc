package org.ruoyi.service.industryfund;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IndustryFundFieldValidatorTest {
    private final IndustryFundOptionService optionService = mock(IndustryFundOptionService.class);
    private final IndustryFundFieldValidator validator = new IndustryFundFieldValidator(optionService);

    @Test
    void convertsChineseAmountToTenThousands() {
        var result = validator.validate("agreementAmount", "amount", "1.25亿元", null);
        assertTrue(result.valid());
        assertEquals(0, ((BigDecimal) result.value()).compareTo(new BigDecimal("12500")));
    }

    @Test
    void normalizesDateAndBoolean() {
        assertEquals("2026-08-09", validator.validate("agreementDate", "date", "2026年8月9日", null).value());
        assertEquals(Boolean.TRUE, validator.validate("isUnicorn", "boolean", "是", null).value());
    }

    @Test
    void mapsSelectLabelToBusinessCode() {
        when(optionService.match("ccy", "人民币"))
            .thenReturn(new IndustryFundOptionService.MatchResult("CNY", "人民币", 1));
        var result = validator.validate("ccy", "select", "人民币", "人民币");
        assertEquals("CNY", result.value());
        assertTrue(result.valid());
    }

    @Test
    void rejectsUnknownSelectValue() {
        var result = validator.validate("ccy", "select", "未知币种", "未知币种");
        assertFalse(result.valid());
        assertNotNull(result.message());
    }

    @Test
    void mapsMultipleLabelsToBusinessCodeList() {
        when(optionService.match("memberList", "金旭东"))
            .thenReturn(new IndustryFundOptionService.MatchResult("1001", "金旭东", 1));
        when(optionService.match("memberList", "李一一"))
            .thenReturn(new IndustryFundOptionService.MatchResult("1002", "李一一", 1));

        var result = validator.validate("memberList", "multi-select", "金旭东、李一一", "金旭东、李一一");

        assertTrue(result.valid());
        assertEquals(List.of("1001", "1002"), result.value());
        assertEquals("金旭东、李一一", result.displayValue());
    }

    @Test
    void validatesSelectAndMultiSelectFromOneMcpBatch() {
        Map<String, IndustryFundOptionService.MatchResult> matches = Map.of(
            IndustryFundFieldValidator.matchKey("ccy", "人民币"),
            new IndustryFundOptionService.MatchResult("CNY", "人民币", 1),
            IndustryFundFieldValidator.matchKey("memberList", "张三"),
            new IndustryFundOptionService.MatchResult("1001", "张三", .98),
            IndustryFundFieldValidator.matchKey("memberList", "李四"),
            new IndustryFundOptionService.MatchResult("1002", "李四", .96));

        var select = validator.validateWithMatches("ccy", "select", "人民币", "人民币", matches);
        var multiple = validator.validateWithMatches("memberList", "multi-select",
            List.of("张三", "李四"), "", matches);

        assertEquals("CNY", select.value());
        assertEquals(List.of("1001", "1002"), multiple.value());
        assertEquals(.96, multiple.score(), .0001);
    }

    @Test
    void reportsMissingMcpMatchWithoutDirectDatabaseFallback() {
        var result = validator.validateWithMatches("ccy", "select", "人民币", "人民币", Map.of());
        assertFalse(result.valid());
        assertTrue(result.message().contains("MCP码值"));
    }
}
