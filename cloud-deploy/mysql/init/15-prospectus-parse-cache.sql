SET @prospectus_cache_ddl = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'biz_prospectus_material'
          AND column_name = 'content_sha256'
    ),
    'DO 0',
    'ALTER TABLE biz_prospectus_material ADD COLUMN content_sha256 BINARY(32) NULL, ADD INDEX idx_prospectus_material_hash (content_sha256)'
);
PREPARE prospectus_cache_stmt FROM @prospectus_cache_ddl;
EXECUTE prospectus_cache_stmt;
DEALLOCATE PREPARE prospectus_cache_stmt;
