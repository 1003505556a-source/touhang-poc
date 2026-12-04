package org.ruoyi.domain.dto.industryfund;

import lombok.Data;

import java.util.List;

/**
 * Skill 对外提供的逻辑工具；MCP 地址和具体工具名由此契约解析。
 */
@Data
public class IndustryFundSkillToolDto {
    private String toolCode;
    private String name;
    private String type;
    private String mcpServerConfigKey;
    private String queryToolName;
    private String matchToolName;
    private List<String> fieldCodes;
    private String instructions;
}
