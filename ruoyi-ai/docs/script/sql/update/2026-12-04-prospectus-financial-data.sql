CREATE TABLE IF NOT EXISTS biz_prospectus_financial_data (
    project_id BIGINT NOT NULL,
    source_revision INT NOT NULL,
    schema_version INT NOT NULL,
    payload LONGTEXT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id),
    CHECK (JSON_VALID(payload))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
