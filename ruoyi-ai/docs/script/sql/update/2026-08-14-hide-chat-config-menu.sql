-- 隐藏“对话管理 > 聊天配置”菜单，不删除路由、权限和业务数据。
UPDATE `sys_menu`
SET `visible` = '1', `update_time` = NOW()
WHERE `menu_id` = 2000210914299142145
  AND `menu_name` = '聊天配置';
