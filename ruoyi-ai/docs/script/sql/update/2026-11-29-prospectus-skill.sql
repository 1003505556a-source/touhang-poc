SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS biz_prospectus_skill (
    tenant_id VARCHAR(20) NOT NULL,
    version_no INT NOT NULL,
    content MEDIUMTEXT NOT NULL,
    change_note VARCHAR(200) NOT NULL DEFAULT '',
    updated_by BIGINT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, version_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO sys_menu
    (menu_id, menu_name, parent_id, order_num, path, component, is_frame,
     is_cache, menu_type, visible, status, perms, icon, create_time, remark)
VALUES
    (19220, '投行撰写', 19200, 3, 'prospectus', 'skill/prospectus/index', 1, 0,
     'C', '0', '0', 'skill:prospectus:manage', 'lucide:file-pen-line', NOW(), '投行募集撰写取数规则与版本')
ON DUPLICATE KEY UPDATE menu_name=VALUES(menu_name), component=VALUES(component), perms=VALUES(perms);
