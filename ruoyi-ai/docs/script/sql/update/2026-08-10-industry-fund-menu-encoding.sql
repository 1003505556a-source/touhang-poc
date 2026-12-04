-- 修复产业基金“码值维护”菜单在非 UTF-8 客户端执行时产生的乱码。
-- 使用 utf8mb4 十六进制字面量，避免迁移客户端字符集再次影响写入。
UPDATE `sys_menu`
SET `menu_name` = CONVERT(0xE7A081E580BCE7BBB4E68AA4 USING utf8mb4),
    `remark` = CONVERT(0xE4BAA7E4B89AE59FBAE98791E8A1A8E58D95E4B88BE68B89E7A081E580BCE7BBB4E68AA4 USING utf8mb4),
    `update_time` = NOW()
WHERE `menu_id` = 19009;
