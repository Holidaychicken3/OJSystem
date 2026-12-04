-- 生产库与账号初始化脚本（需管理员执行，本阶段未自动执行）
-- 用途：创建 ojsystem 库与双账号（Q-09）。
-- 注意：执行前请替换 CHANGE_ME_* 为实际密码，并把执行记录写入审批/变更清单。
-- 仅授权本机访问；如服务端与数据库分离，把 'localhost' 改为实际网段。

CREATE DATABASE IF NOT EXISTS ojsystem
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 应用账号：仅 DML，无 DDL（Q-09）
CREATE USER IF NOT EXISTS 'ojsystem_app'@'localhost' IDENTIFIED BY 'CHANGE_ME_APP';
GRANT SELECT, INSERT, UPDATE, DELETE ON ojsystem.* TO 'ojsystem_app'@'localhost';

-- DDL 账号：建表与结构变更专用，应用程序不得使用
CREATE USER IF NOT EXISTS 'ojsystem_ddl'@'localhost' IDENTIFIED BY 'CHANGE_ME_DDL';
GRANT ALL PRIVILEGES ON ojsystem.* TO 'ojsystem_ddl'@'localhost';

FLUSH PRIVILEGES;

-- 执行顺序：
--   1) 00_create_database.sql（本文件，管理员）
--   2) 01_schema.sql（DDL 账号，可重复执行）
--   3) 02_init_data.sql（可选，演示数据）
-- 回滚：99_rollback.sql（仅删表，不删库/账号）
