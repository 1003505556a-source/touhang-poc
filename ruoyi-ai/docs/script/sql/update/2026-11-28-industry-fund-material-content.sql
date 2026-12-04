SET @add_industry_fund_material_content = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'industry_fund_material'
          AND column_name = 'parsed_content'
    ),
    'DO 0',
    'ALTER TABLE industry_fund_material ADD COLUMN parsed_content LONGTEXT NULL AFTER file_hash'
);
PREPARE add_industry_fund_material_content FROM @add_industry_fund_material_content;
EXECUTE add_industry_fund_material_content;
DEALLOCATE PREPARE add_industry_fund_material_content;
