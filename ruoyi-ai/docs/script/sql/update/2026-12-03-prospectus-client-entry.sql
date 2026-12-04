SET @client_prospectus_ddl = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'biz_prospectus_project'
          AND column_name = 'client_request'
    ),
    'DO 0',
    'ALTER TABLE biz_prospectus_project ADD COLUMN client_request VARCHAR(2000) NULL'
);
PREPARE client_prospectus_stmt FROM @client_prospectus_ddl;
EXECUTE client_prospectus_stmt;
DEALLOCATE PREPARE client_prospectus_stmt;
