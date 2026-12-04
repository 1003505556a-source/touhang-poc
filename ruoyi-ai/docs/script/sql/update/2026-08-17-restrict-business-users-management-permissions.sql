-- 限制业务用户 k61859、nbcb 的后台管理权限。
--
-- 目标：
-- 1. 移除“系统管理”和“对话管理”整棵菜单树，避免进入后台管理页面；
-- 2. 以隐藏权限方式保留聊天会话、聊天消息和文件上传能力；
-- 3. 保留财报分析结果查看/下载和智能填单能力；
-- 4. 不授予财报结果删除权限。
--
-- 安全保护：只调整仅分配给上述两个账号的角色。如果角色还分配给其他有效用户，
-- 该角色会被自动跳过，防止误伤其他账号。本脚本幂等，可重复执行。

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

-- 收集系统管理(1)和对话管理(2000209300188356609)的所有后代菜单。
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

-- 普通业务用户只查看、下载财报结果，不允许删除结果。
DELETE role_menu
FROM `sys_role_menu` role_menu
INNER JOIN `tmp_business_user_roles` target_role
    ON target_role.`role_id` = role_menu.`role_id`
WHERE role_menu.`menu_id` = 19103;

-- 回补用户端运行所需的最小权限。父级管理目录不回补，因此不会显示管理菜单。
DROP TEMPORARY TABLE IF EXISTS `tmp_business_runtime_menus`;
CREATE TEMPORARY TABLE `tmp_business_runtime_menus` (
    `menu_id` BIGINT NOT NULL PRIMARY KEY
);

INSERT INTO `tmp_business_runtime_menus` (`menu_id`) VALUES
    -- 用户端聊天：会话
    (2099010100000000001),
    (2099010100000000002),
    (2099010100000000003),
    (2099010100000000004),
    (2099010100000000005),
    (2099010100000000006),
    -- 用户端聊天：消息
    (2000210914680823809),
    (2000210914680823810),
    (2000210914680823811),
    (2000210914680823812),
    (2000210914680823813),
    (2000210914680823814),
    -- 公共文件上传（仅回补功能权限，不回补系统管理/文件管理菜单）
    (1601),
    -- 财报分析结果：菜单、查询、下载
    (19100),
    (19101),
    (19102),
    (19104),
    -- 智能填单：菜单、详情路由和业务操作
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

-- 执行结果：应返回两个角色，且两个管理目录授权数均为 0。
SELECT role_info.`role_id`, role_info.`role_name`, role_info.`role_key`,
       SUM(CASE WHEN role_menu.`menu_id` = 1 THEN 1 ELSE 0 END) AS `system_management_root_count`,
       SUM(CASE WHEN role_menu.`menu_id` = 2000209300188356609 THEN 1 ELSE 0 END) AS `chat_management_root_count`,
       SUM(CASE WHEN runtime_menu.`menu_id` IS NOT NULL THEN 1 ELSE 0 END) AS `runtime_permission_count`
FROM `tmp_business_user_roles` target_role
INNER JOIN `sys_role` role_info
    ON role_info.`role_id` = target_role.`role_id`
LEFT JOIN `sys_role_menu` role_menu
    ON role_menu.`role_id` = target_role.`role_id`
LEFT JOIN `tmp_business_runtime_menus` runtime_menu
    ON runtime_menu.`menu_id` = role_menu.`menu_id`
GROUP BY role_info.`role_id`, role_info.`role_name`, role_info.`role_key`;

DROP TEMPORARY TABLE IF EXISTS `tmp_business_runtime_menus`;
DROP TEMPORARY TABLE IF EXISTS `tmp_restricted_management_menus`;
DROP TEMPORARY TABLE IF EXISTS `tmp_business_user_roles`;
