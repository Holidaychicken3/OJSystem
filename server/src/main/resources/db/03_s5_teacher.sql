-- S5 教师端迁移（可重复执行）
-- 说明：MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS，这里用 information_schema 判断后执行 DDL。
-- 每个语句块以分号分隔，便于 TestDatabase 的按分号切分执行；DDL 字符串内部不含分号。

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE problem ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''DRAFT'' AFTER difficulty',
    'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'problem' AND column_name = 'status');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE problem_version MODIFY COLUMN checker_source MEDIUMTEXT NULL, ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''DRAFT'' AFTER data_source, ADD COLUMN generator_file_name VARCHAR(128) NULL, ADD COLUMN generator_size_bytes INT NULL, ADD COLUMN generator_sha256 CHAR(64) NULL, ADD COLUMN reference_file_name VARCHAR(128) NULL, ADD COLUMN reference_size_bytes INT NULL, ADD COLUMN reference_sha256 CHAR(64) NULL, ADD COLUMN checker_file_name VARCHAR(128) NULL, ADD COLUMN checker_size_bytes INT NULL, ADD COLUMN checker_sha256 CHAR(64) NULL, ADD COLUMN checker_checked_at DATETIME(3) NULL, ADD COLUMN checker_check_passed TINYINT(1) NOT NULL DEFAULT 0, ADD COLUMN health_checked_at DATETIME(3) NULL, ADD COLUMN health_check_passed TINYINT(1) NOT NULL DEFAULT 0, ADD COLUMN frozen_at DATETIME(3) NULL',
    'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'problem_version' AND column_name = 'status');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
