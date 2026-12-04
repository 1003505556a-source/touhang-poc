SET @prospectus_client_data_ddl = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'biz_prospectus_material'
          AND column_name = 'client_data'
    ),
    'DO 0',
    'ALTER TABLE biz_prospectus_material ADD COLUMN client_data LONGTEXT NULL'
);
PREPARE prospectus_client_data_stmt FROM @prospectus_client_data_ddl;
EXECUTE prospectus_client_data_stmt;
DEALLOCATE PREPARE prospectus_client_data_stmt;
