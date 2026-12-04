-- 显示财报 Prompt管理；小写 prompt管理 作为重复菜单继续隐藏。
UPDATE `sys_menu`
SET `visible` = '0', `update_time` = NOW()
WHERE `parent_id` = 0
  AND `menu_id` = 19300;
