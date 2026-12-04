-- 将智能填单、码值维护移动到“业务管理”，保留页面路径和权限。
UPDATE `sys_menu`
SET `parent_id` = 19100, `order_num` = 2, `update_time` = NOW()
WHERE `menu_id` = 19001;

UPDATE `sys_menu`
SET `parent_id` = 19100, `order_num` = 3, `update_time` = NOW()
WHERE `menu_id` = 19009;

-- 搬移后“产业基金”只剩隐藏的详情路由，隐藏空目录。
UPDATE `sys_menu`
SET `visible` = '1', `update_time` = NOW()
WHERE `menu_id` = 19000;
