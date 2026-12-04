-- 初始化演示数据（可选，仅用于生产库手工执行，测试库不加载）
-- R-05 未定：初始密码策略未确认，因此账号一律 disabled，password_hash 为占位符。
-- 待 R-05 确认后，由管理员命令设置密码并启用账号。

INSERT IGNORE INTO app_user
    (account, display_name, password_hash, role, class_name, enabled, created_at, updated_at)
VALUES
    ('admin',   '系统管理员', 'CHANGE_ME', 'ADMIN',   NULL,          0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('T1001',   '演示教师',   'CHANGE_ME', 'TEACHER', NULL,          0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('20230001','演示学生',   'CHANGE_ME', 'STUDENT', '计算机2301',  0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
