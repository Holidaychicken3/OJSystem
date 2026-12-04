-- 回滚脚本：删除本系统全部表（不删库、不删账号）
-- 用于开发/测试环境重建；生产执行前必须备份（高风险闸门）。

SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS submission_status_event;
DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS approval;
DROP TABLE IF EXISTS ai_analysis;
DROP TABLE IF EXISTS case_result;
DROP TABLE IF EXISTS judge_record;
DROP TABLE IF EXISTS submission;
DROP TABLE IF EXISTS test_case;
DROP TABLE IF EXISTS problem_version;
DROP TABLE IF EXISTS problem;
DROP TABLE IF EXISTS app_user;

SET FOREIGN_KEY_CHECKS = 1;
