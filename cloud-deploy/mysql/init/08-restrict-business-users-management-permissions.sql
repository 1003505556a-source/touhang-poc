-- Docker 首次初始化数据库时，限制 k61859、nbcb 的后台管理权限。
-- 仅调整没有分配给其他有效用户的目标角色。

SET NAMES utf8mb4;

DROP TEMPORARY TABLE IF EXISTS `tmp_business_user_roles`;
CREATE TEMPORARY TABLE `tmp_business_user_roles` (
    `role_id` BIGINT NOT NULL PRIMARY KEY
);

INSERT INTO `tmp_business_user_roles` (`role_id`)
SELECT DISTINCT target_relation.`role_id`
FROM `sys_user_role` target_relation
INNER JOIN `sys_user` target_user
    ON target_user.`user_id` = target_relation.`user_id`
INNER JOIN `sys_role` target_role
    ON target_role.`role_id` = target_relation.`role_id`
WHERE target_user.`tenant_id` = '000000'
  AND target_user.`user_name` IN ('k61859', 'nbcb')
  AND target_user.`del_flag` = '0'
  AND target_role.`tenant_id` = '000000'
  AND target_role.`status` = '0'
  AND target_role.`del_flag` = '0'
  AND NOT EXISTS (
      SELECT 1
      FROM `sys_user_role` other_relation
      INNER JOIN `sys_user` other_user
          ON other_user.`user_id` = other_relation.`user_id`
      WHERE other_relation.`role_id` = target_relation.`role_id`
        AND other_user.`del_flag` = '0'
        AND NOT (
            other_user.`tenant_id` = '000000'
            AND other_user.`user_name` IN ('k61859', 'nbcb')
        )
  );

DROP TEMPORARY TABLE IF EXISTS `tmp_restricted_management_menus`;
CREATE TEMPORARY TABLE `tmp_restricted_management_menus` (
    `menu_id` BIGINT NOT NULL PRIMARY KEY
);

INSERT INTO `tmp_restricted_management_menus` (`menu_id`)
WITH RECURSIVE `restricted_tree` AS (
    SELECT `menu_id`
    FROM `sys_menu`
    WHERE `menu_id` IN (1, 2000209300188356609)

    UNION ALL

    SELECT child.`menu_id`
    FROM `sys_menu` child
    INNER JOIN `restricted_tree` parent
        ON child.`parent_id` = parent.`menu_id`
)
SELECT `menu_id`
FROM `restricted_tree`;

DELETE role_menu
FROM `sys_role_menu` role_menu
INNER JOIN `tmp_business_user_roles` target_role
    ON target_role.`role_id` = role_menu.`role_id`
INNER JOIN `tmp_restricted_management_menus` restricted_menu
    ON restricted_menu.`menu_id` = role_menu.`menu_id`;

-- 财报结果仅允许查看和下载。
DELETE role_menu
FROM `sys_role_menu` role_menu
INNER JOIN `tmp_business_user_roles` target_role
    ON target_role.`role_id` = role_menu.`role_id`
WHERE role_menu.`menu_id` = 19103;

DROP TEMPORARY TABLE IF EXISTS `tmp_business_runtime_menus`;
CREATE TEMPORARY TABLE `tmp_business_runtime_menus` (
    `menu_id` BIGINT NOT NULL PRIMARY KEY
);

INSERT INTO `tmp_business_runtime_menus` (`menu_id`) VALUES
    -- 聊天会话和消息（不包含“对话管理”父目录）
    (2099010100000000001),
    (2099010100000000002),
    (2099010100000000003),
    (2099010100000000004),
    (2099010100000000005),
    (2099010100000000006),
    (2000210914680823809),
    (2000210914680823810),
    (2000210914680823811),
    (2000210914680823812),
    (2000210914680823813),
    (2000210914680823814),
    -- 文件上传
    (1601),
    -- 财报分析结果查看和下载
    (19100),
    (19101),
    (19102),
    (19104),
    -- 智能填单
    (19000),
    (19001),
    (19002),
    (19003),
    (19004),
    (19005),
    (19006),
    (19007),
    (19008);

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT target_role.`role_id`, required_menu.`menu_id`
FROM `tmp_business_user_roles` target_role
CROSS JOIN `tmp_business_runtime_menus` required_menu
INNER JOIN `sys_menu` existing_menu
    ON existing_menu.`menu_id` = required_menu.`menu_id`
LEFT JOIN `sys_role_menu` existing_permission
    ON existing_permission.`role_id` = target_role.`role_id`
   AND existing_permission.`menu_id` = required_menu.`menu_id`
WHERE existing_permission.`role_id` IS NULL;

DROP TEMPORARY TABLE IF EXISTS `tmp_business_runtime_menus`;
DROP TEMPORARY TABLE IF EXISTS `tmp_restricted_management_menus`;
DROP TEMPORARY TABLE IF EXISTS `tmp_business_user_roles`;
