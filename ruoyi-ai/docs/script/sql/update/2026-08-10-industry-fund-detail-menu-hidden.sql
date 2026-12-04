-- 产业基金填单详情仅作为列表跳转路由，不在左侧菜单展示。可重复执行。
UPDATE `sys_menu`
SET `visible` = '1',
    `status` = '0',
    `path` = 'smart-form/edit/:id',
    `component` = 'industry-fund/form/index',
    `update_time` = NOW()
WHERE `menu_id` = 19008;
