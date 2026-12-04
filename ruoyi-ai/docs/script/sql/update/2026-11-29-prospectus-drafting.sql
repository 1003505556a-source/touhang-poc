SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS biz_prospectus_project (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id VARCHAR(20) NOT NULL,
    owner_id BIGINT NOT NULL,
    name VARCHAR(140) NOT NULL,
    period VARCHAR(80) NOT NULL,
    model_id BIGINT NOT NULL,
    source_revision INT NOT NULL DEFAULT 0,
    revision INT NOT NULL DEFAULT 0,
    outline LONGTEXT NULL,
    draft LONGTEXT NULL,
    job_state VARCHAR(12) NOT NULL DEFAULT 'IDLE',
    job_token VARCHAR(36) NULL,
    job_progress INT NOT NULL DEFAULT 0,
    job_total INT NOT NULL DEFAULT 0,
    job_message VARCHAR(400) NULL,
    job_heartbeat DATETIME NULL,
    job_tokens BIGINT NOT NULL DEFAULT 0,
    job_elapsed_ms BIGINT NOT NULL DEFAULT 0,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_prospectus_owner (tenant_id, owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS biz_prospectus_material (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    oss_id BIGINT NOT NULL,
    kind VARCHAR(12) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    active TINYINT NOT NULL DEFAULT 1,
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    parse_token VARCHAR(36) NULL,
    passages LONGTEXT NULL,
    error_message VARCHAR(400) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_prospectus_material_project (project_id, active, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO sys_menu
    (menu_id, menu_name, parent_id, order_num, path, component, is_frame,
     is_cache, menu_type, visible, status, perms, icon, create_time, remark)
VALUES
    (19120, '投行募集智能撰写', 19100, 4, 'prospectus', 'business/prospectus/index',
     1, 0, 'C', '0', '0', 'business:prospectus:use', 'lucide:file-pen-line', NOW(), '募集说明书项目、材料、撰写与审核')
ON DUPLICATE KEY UPDATE menu_name = VALUES(menu_name), component = VALUES(component), perms = VALUES(perms);
