package org.ruoyi.service.industryfund;

import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionVo;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

@Component
@RequiredArgsConstructor
public class IndustryFundFieldValidator {
    private final IndustryFundOptionService optionService;
    private static final List<DateTimeFormatter> DATES = List.of(
        DateTimeFormatter.ISO_LOCAL_DATE, DateTimeFormatter.ofPattern("yyyy/M/d"),
        DateTimeFormatter.ofPattern("yyyy.M.d"), DateTimeFormatter.ofPattern("yyyy年M月d日"));

    public ValidationResult validate(String fieldCode, String type, Object value, String displayValue) {
        return validate(fieldCode, type, value, displayValue, null);
    }

    public ValidationResult validate(String fieldCode, String type, Object value, String displayValue,
                                     Map<String, List<IndustryFundOptionVo>> optionIndex) {
        if (value == null) return new ValidationResult(null, displayValue, false, "识别值为空", 0);
        try {
            return switch (type) {
                case "amount" -> amount(value);
                case "number" -> number(value);
                case "date" -> date(value);
                case "boolean" -> bool(value);
                case "select", "tree-select" -> select(fieldCode, value, displayValue, optionIndex);
                case "multi-select" -> multiSelect(fieldCode, value, displayValue, optionIndex);
                default -> new ValidationResult(value, StringUtils.defaultIfBlank(displayValue, value.toString()), true, null, 1);
            };
        } catch (Exception e) {
            return new ValidationResult(value, displayValue, false, e.getMessage(), 0);
        }
    }

    public ValidationResult validateWithMatches(String fieldCode, String type, Object value, String displayValue,
                                                Map<String, IndustryFundOptionService.MatchResult> matches) {
        if (!"select".equals(type) && !"multi-select".equals(type) && !"tree-select".equals(type)) {
            return validate(fieldCode, type, value, displayValue, (Map<String, List<IndustryFundOptionVo>>) null);
        }
        if (value == null) return new ValidationResult(null, displayValue, false, "识别值为空", 0);
        try {
            if ("select".equals(type) || "tree-select".equals(type)) {
                String text = StringUtils.defaultIfBlank(displayValue, value.toString());
                IndustryFundOptionService.MatchResult match = matches.get(matchKey(fieldCode, text));
                if (match == null) return new ValidationResult(value, text, false, "未在MCP码值中找到可靠匹配，请人工确认", .5);
                return new ValidationResult(match.value(), match.label(), true, null, match.score());
            }
            List<String> inputs = splitValues(value, displayValue);
            if (inputs.isEmpty()) return new ValidationResult(value, displayValue, false, "识别值为空", 0);
            List<String> values = new ArrayList<>(); List<String> labels = new ArrayList<>(); double score = 1;
            for (String input : inputs) {
                IndustryFundOptionService.MatchResult match = matches.get(matchKey(fieldCode, input));
                if (match == null) return new ValidationResult(value, String.join("、", inputs), false,
                    "未在MCP码值中找到“" + input + "”，请人工确认", .5);
                if (!values.contains(match.value())) { values.add(match.value()); labels.add(match.label()); }
                score = Math.min(score, match.score());
            }
            return new ValidationResult(values, String.join("、", labels), true, null, score);
        } catch (Exception e) {
            return new ValidationResult(value, displayValue, false, e.getMessage(), 0);
        }
    }

    private ValidationResult amount(Object raw) {
        if (raw instanceof Number number) return valid(decimal(number.toString()), number.toString(), 1);
        String text = raw.toString().replace(",", "").replace("，", "").replace("人民币", "").replace("RMB", "").trim();
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("[-+]?\\d+(?:\\.\\d+)?").matcher(text);
        if (!matcher.find()) throw new IllegalArgumentException("金额格式无法识别");
        BigDecimal value = new BigDecimal(matcher.group());
        if (text.contains("亿")) value = value.multiply(BigDecimal.valueOf(10_000));
        else if (text.contains("元") && !text.contains("万元")) value = value.divide(BigDecimal.valueOf(10_000), 6, RoundingMode.HALF_UP);
        value = decimal(value.toPlainString());
        return valid(value, value.stripTrailingZeros().toPlainString() + "万元", 1);
    }

    private ValidationResult number(Object raw) {
        String text = raw.toString().replace("%", "").trim();
        BigDecimal value = decimal(text); return valid(value, value.stripTrailingZeros().toPlainString(), 1);
    }

    private ValidationResult date(Object raw) {
        String text = raw.toString().trim();
        for (DateTimeFormatter formatter : DATES) {
            try { String value = LocalDate.parse(text, formatter).toString(); return valid(value, value, 1); }
            catch (DateTimeParseException ignored) { }
        }
        throw new IllegalArgumentException("日期格式无法识别");
    }

    private ValidationResult bool(Object raw) {
        if (raw instanceof Boolean value) return valid(value, value ? "是" : "否", 1);
        String text = raw.toString().trim().toLowerCase(Locale.ROOT);
        if (List.of("true", "1", "是", "有", "属于").contains(text)) return valid(true, "是", 1);
        if (List.of("false", "0", "否", "无", "不属于").contains(text)) return valid(false, "否", 1);
        throw new IllegalArgumentException("布尔值无法识别");
    }

    private ValidationResult select(String fieldCode, Object raw, String display,
                                    Map<String, List<IndustryFundOptionVo>> optionIndex) {
        String text = StringUtils.defaultIfBlank(display, raw.toString());
        IndustryFundOptionService.MatchResult match = match(fieldCode, text, optionIndex);
        if (match == null) return new ValidationResult(raw, text, false, "未在当前码值中找到可靠匹配，请人工确认", .5);
        return new ValidationResult(match.value(), match.label(), true, null, match.score());
    }

    private ValidationResult multiSelect(String fieldCode, Object raw, String display,
                                         Map<String, List<IndustryFundOptionVo>> optionIndex) {
        List<String> inputs = splitValues(raw, display);
        if (inputs.isEmpty()) return new ValidationResult(raw, display, false, "识别值为空", 0);

        List<String> values = new java.util.ArrayList<>();
        List<String> labels = new java.util.ArrayList<>();
        double score = 1;
        for (String input : inputs) {
            IndustryFundOptionService.MatchResult match = match(fieldCode, input, optionIndex);
            if (match == null) {
                return new ValidationResult(raw, String.join("、", inputs), false,
                    "未在当前码值中找到“" + input + "”，请人工确认", .5);
            }
            if (!values.contains(match.value())) {
                values.add(match.value());
                labels.add(match.label());
            }
            score = Math.min(score, match.score());
        }
        return new ValidationResult(values, String.join("、", labels), true, null, score);
    }

    public static String matchKey(String fieldCode, String input) {
        return StringUtils.defaultString(fieldCode).trim() + "\u0000"
            + StringUtils.defaultString(input).trim().toLowerCase(Locale.ROOT);
    }

    private List<String> splitValues(Object raw, String display) {
        if (raw instanceof Collection<?> values) {
            return values.stream().filter(Objects::nonNull).map(Object::toString)
                .filter(StringUtils::isNotBlank).toList();
        }
        String text = StringUtils.defaultIfBlank(display, raw.toString());
        return Arrays.stream(text.split("[、,，;；/\\n]+"))
            .map(String::trim).filter(StringUtils::isNotBlank).toList();
    }

    private IndustryFundOptionService.MatchResult match(String fieldCode, String input,
                                                        Map<String, List<IndustryFundOptionVo>> optionIndex) {
        if (optionIndex == null) return optionService.match(fieldCode, input);
        return optionService.match(input, optionIndex.getOrDefault(fieldCode, List.of()));
    }

    private BigDecimal decimal(String value) { return new BigDecimal(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros(); }
    private ValidationResult valid(Object value, String display, double score) { return new ValidationResult(value, display, true, null, score); }
    public record ValidationResult(Object value, String displayValue, boolean valid, String message, double score) { }
}
