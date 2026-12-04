SET @dimension_ddl = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'biz_prospectus_skill'
          AND column_name = 'dimension'
    ),
    'DO 0',
    'ALTER TABLE biz_prospectus_skill ADD COLUMN dimension JSON NULL'
);
PREPARE prospectus_dimension_stmt FROM @dimension_ddl;
EXECUTE prospectus_dimension_stmt;
DEALLOCATE PREPARE prospectus_dimension_stmt;
