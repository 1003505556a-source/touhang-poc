-- 产业基金智能填单：沉淀材料中的字段别名。可重复执行。
SET @add_source_expression = IF(
  EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'industry_fund_field_suggestion'
      AND column_name = 'source_expression'
  ),
  'SELECT 1',
  'ALTER TABLE `industry_fund_field_suggestion` ADD COLUMN `source_expression` varchar(255) NULL COMMENT ''材料中的字段原文名称、标签或表头'' AFTER `field_code`'
);
PREPARE add_source_expression_stmt FROM @add_source_expression;
EXECUTE add_source_expression_stmt;
DEALLOCATE PREPARE add_source_expression_stmt;
