-- 普通用户补齐智能填单业务权限。
--
-- 仅授权普通用户使用智能填单所需的列表、详情、增删改、文件上传、材料识别与导出能力；
-- 不授权 Prompt、Skill、MCP Mock、下拉选项维护和格式经验发布等管理能力。
-- 本脚本幂等，可重复执行。

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT required.`role_id`, required.`menu_id`
FROM (
    -- 智能填单列表所在的可见菜单
    SELECT 2099010100000000030 AS `role_id`, 19100 AS `menu_id`
    UNION ALL SELECT 2099010100000000030, 19001
    -- 填单详情动态路由及其父级（父级自身为隐藏菜单）
    UNION ALL SELECT 2099010100000000030, 19000
    UNION ALL SELECT 2099010100000000030, 19008
    -- 普通用户的智能填单业务操作
    UNION ALL SELECT 2099010100000000030, 19002
    UNION ALL SELECT 2099010100000000030, 19003
    UNION ALL SELECT 2099010100000000030, 19004
    UNION ALL SELECT 2099010100000000030, 19005
    UNION ALL SELECT 2099010100000000030, 19006
    UNION ALL SELECT 2099010100000000030, 19007
    -- 页面先调用公共 OSS 接口上传文件，再把 ossId 绑定到填单草稿
    UNION ALL SELECT 2099010100000000030, 1601
) AS required
LEFT JOIN `sys_role_menu` existing
    ON existing.`role_id` = required.`role_id`
    AND existing.`menu_id` = required.`menu_id`
WHERE existing.`role_id` IS NULL;
