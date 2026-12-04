package org.ruoyi.service.industryfund;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class IndustryFundOptionSeedTest {
    private static final Set<String> REQUIRED_VISIBLE_OPTION_FIELDS = Set.of(
        "companyId", "fundId", "investmentRound", "projectState", "enterpriseStage", "projectActive",
        "projectSource", "industryType", "sourceOfSubjectMatter", "projectLeader", "memberList",
        "departmentId", "riskControlId", "regionCode", "ccy");

    @Test
    void seedContainsRequiredBusinessFieldsAndNoDuplicateValues() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/industry-fund/options-seed.json")) {
            assertNotNull(input);
            JsonNode rows = new ObjectMapper().readTree(input);
            assertTrue(rows.size() > 1000);
            Set<String> fields = new HashSet<>();
            Set<String> keys = new HashSet<>();
            for (JsonNode row : rows) {
                String field = row.path("fieldCode").asText();
                String value = row.path("optionValue").asText();
                fields.add(field);
                assertTrue(keys.add(field + ":" + value), "duplicate option: " + field + ":" + value);
                assertFalse(row.path("optionLabel").asText().isBlank());
            }
            Set<String> missing = new HashSet<>(REQUIRED_VISIBLE_OPTION_FIELDS);
            missing.removeAll(fields);
            assertTrue(missing.isEmpty(), "missing option fields: " + missing);
        }
    }
}
