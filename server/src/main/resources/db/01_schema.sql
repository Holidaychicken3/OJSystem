-- OJSystem 表结构（MySQL 8.0，InnoDB，utf8mb4）
-- 约定：所有 DATETIME(3) 均按 UTC 存储；应用层使用 Instant(UTC) 读写。
-- 本脚本可重复执行（CREATE TABLE IF NOT EXISTS），不包含 USE / CREATE DATABASE。

CREATE TABLE IF NOT EXISTS app_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    account       VARCHAR(64)  NOT NULL COMMENT '学号或工号，登录名',
    display_name  VARCHAR(64)  NOT NULL COMMENT '姓名',
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(16)  NOT NULL COMMENT 'STUDENT / TEACHER / ADMIN',
    class_name    VARCHAR(64)  NULL COMMENT '班级，教师与管理员可为空',
    enabled       TINYINT(1)   NOT NULL DEFAULT 1,
    created_at    DATETIME(3)  NOT NULL,
    updated_at    DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_account (account),
    KEY idx_user_role (role),
    KEY idx_user_class (class_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户';

CREATE TABLE IF NOT EXISTS problem (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    title              VARCHAR(200) NOT NULL,
    statement_md       MEDIUMTEXT   NOT NULL COMMENT '题面 Markdown',
    input_spec         TEXT         NULL COMMENT '输入说明',
    output_spec        TEXT         NULL COMMENT '输出说明',
    sample_md          TEXT         NULL COMMENT '样例',
    knowledge_points   VARCHAR(255) NULL COMMENT '知识点，逗号分隔',
    difficulty         VARCHAR(16)  NULL,
    status             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED',
    current_version_id BIGINT       NULL COMMENT '当前发布版本，无外键以避免与 problem_version 循环依赖',
    created_by         BIGINT       NOT NULL,
    created_at         DATETIME(3)  NOT NULL,
    updated_at         DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_problem_creator (created_by),
    KEY idx_problem_current_version (current_version_id),
    CONSTRAINT fk_problem_creator FOREIGN KEY (created_by) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='题目';

CREATE TABLE IF NOT EXISTS problem_version (
    id                        BIGINT      NOT NULL AUTO_INCREMENT,
    problem_id                BIGINT      NOT NULL,
    version_no                INT         NOT NULL,
    data_source               VARCHAR(16) NOT NULL COMMENT 'IMPORTED / GENERATED',
    status                    VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / CHECKED / PUBLISHED',
    generator_source          MEDIUMTEXT  NULL COMMENT '模式 B 输入生成器源码',
    reference_solution_source MEDIUMTEXT  NULL COMMENT '模式 B 参考解源码',
    checker_source            MEDIUMTEXT  NULL COMMENT '校验器源码',
    generator_file_name       VARCHAR(128) NULL,
    generator_size_bytes      INT          NULL,
    generator_sha256          CHAR(64)     NULL,
    reference_file_name       VARCHAR(128) NULL,
    reference_size_bytes      INT          NULL,
    reference_sha256          CHAR(64)     NULL,
    checker_file_name         VARCHAR(128) NULL,
    checker_size_bytes        INT          NULL,
    checker_sha256            CHAR(64)     NULL,
    time_limit_ms             INT         NOT NULL,
    memory_limit_mb           INT         NOT NULL,
    case_count                INT         NOT NULL,
    random_seed               BIGINT      NULL,
    data_hash                 VARCHAR(64) NULL,
    checker_checked_at        DATETIME(3) NULL,
    checker_check_passed      TINYINT(1)  NOT NULL DEFAULT 0,
    health_checked_at         DATETIME(3) NULL,
    health_check_passed       TINYINT(1)  NOT NULL DEFAULT 0,
    frozen_at                 DATETIME(3) NULL,
    created_by                BIGINT      NOT NULL,
    created_at                DATETIME(3) NOT NULL,
    confirmed_by              BIGINT      NULL,
    confirmed_at              DATETIME(3) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_version_problem_no (problem_id, version_no),
    KEY idx_version_created_by (created_by),
    CONSTRAINT fk_version_problem FOREIGN KEY (problem_id) REFERENCES problem (id),
    CONSTRAINT fk_version_created_by FOREIGN KEY (created_by) REFERENCES app_user (id),
    CONSTRAINT fk_version_confirmed_by FOREIGN KEY (confirmed_by) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='题目版本（不可变快照）';

CREATE TABLE IF NOT EXISTS test_case (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    version_id      BIGINT      NOT NULL,
    case_no         INT         NOT NULL,
    input_text      MEDIUMTEXT  NOT NULL,
    expected_output MEDIUMTEXT  NOT NULL,
    source          VARCHAR(16) NOT NULL COMMENT 'IMPORTED / GENERATED',
    input_hash      VARCHAR(64) NULL,
    expected_hash   VARCHAR(64) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_case_version_no (version_id, case_no),
    CONSTRAINT fk_case_version FOREIGN KEY (version_id) REFERENCES problem_version (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试用例（输入与期望输出成对固化）';

CREATE TABLE IF NOT EXISTS submission (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    student_id  BIGINT      NOT NULL,
    problem_id  BIGINT      NOT NULL,
    version_id  BIGINT      NOT NULL,
    code        MEDIUMTEXT  NOT NULL,
    code_hash   CHAR(64)    NOT NULL COMMENT 'SHA-256',
    language    VARCHAR(16) NOT NULL DEFAULT 'java',
    status      VARCHAR(32) NOT NULL,
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_submission_student_time (student_id, created_at),
    KEY idx_submission_problem_time (problem_id, created_at),
    KEY idx_submission_duplicate (student_id, problem_id, code_hash),
    KEY idx_submission_status (status),
    CONSTRAINT fk_submission_student FOREIGN KEY (student_id) REFERENCES app_user (id),
    CONSTRAINT fk_submission_problem FOREIGN KEY (problem_id) REFERENCES problem (id),
    CONSTRAINT fk_submission_version FOREIGN KEY (version_id) REFERENCES problem_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='提交';

CREATE TABLE IF NOT EXISTS judge_record (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    submission_id  BIGINT      NOT NULL,
    version_id     BIGINT      NOT NULL,
    overall_status VARCHAR(32) NOT NULL,
    total_cases    INT         NOT NULL,
    passed_cases   INT         NOT NULL,
    elapsed_ms     BIGINT      NOT NULL,
    heap_peak_mb   INT         NULL,
    rss_peak_mb    INT         NULL,
    error_code     VARCHAR(32) NULL,
    started_at     DATETIME(3) NOT NULL,
    finished_at    DATETIME(3) NULL,
    PRIMARY KEY (id),
    KEY idx_record_submission (submission_id),
    KEY idx_record_version (version_id),
    CONSTRAINT fk_record_submission FOREIGN KEY (submission_id) REFERENCES submission (id),
    CONSTRAINT fk_record_version FOREIGN KEY (version_id) REFERENCES problem_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='判题记录';

CREATE TABLE IF NOT EXISTS case_result (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    judge_record_id BIGINT      NOT NULL,
    case_no         INT         NOT NULL,
    status          VARCHAR(16) NOT NULL COMMENT 'PASSED / FAILED / NOT_RUN',
    elapsed_ms      BIGINT      NOT NULL,
    heap_peak_mb    INT         NULL,
    rss_peak_mb     INT         NULL,
    reason_code     VARCHAR(32) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_case_result_record_no (judge_record_id, case_no),
    CONSTRAINT fk_case_result_record FOREIGN KEY (judge_record_id) REFERENCES judge_record (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='逐用例结果';

CREATE TABLE IF NOT EXISTS ai_analysis (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    submission_id      BIGINT       NOT NULL,
    problem_version_id BIGINT       NULL,
    code_hash          CHAR(64)     NOT NULL,
    analysis_type      VARCHAR(32)  NOT NULL COMMENT 'STUDENT_ANALYSIS / TEACHING_SUMMARY',
    cache_key          VARCHAR(255) NOT NULL,
    result_json        MEDIUMTEXT   NULL,
    model_id           VARCHAR(128) NULL,
    elapsed_ms         BIGINT       NOT NULL DEFAULT 0,
    status             VARCHAR(16)  NOT NULL,
    created_at         DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_analysis_cache (cache_key),
    KEY idx_analysis_submission (submission_id),
    CONSTRAINT fk_analysis_submission FOREIGN KEY (submission_id) REFERENCES submission (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 分析记录（含教师手动错误类型总结）';

CREATE TABLE IF NOT EXISTS approval (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    action         VARCHAR(32)  NOT NULL COMMENT 'PROBLEM_PUBLISH / SCRIPT_ENABLE / BATCH_REJUDGE',
    object_type    VARCHAR(32)  NOT NULL,
    object_id      BIGINT       NOT NULL,
    object_version INT          NULL,
    operator_id    BIGINT       NOT NULL,
    operated_at    DATETIME(3)  NOT NULL,
    conclusion     VARCHAR(32)  NOT NULL,
    comment        VARCHAR(500) NULL,
    PRIMARY KEY (id),
    KEY idx_approval_object (object_type, object_id),
    KEY idx_approval_operator (operator_id, operated_at),
    CONSTRAINT fk_approval_operator FOREIGN KEY (operator_id) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批记录';

CREATE TABLE IF NOT EXISTS audit_log (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    user_id        BIGINT        NULL COMMENT '登录失败等场景可为空',
    action         VARCHAR(64)   NOT NULL,
    object_type    VARCHAR(32)   NULL,
    object_id      VARCHAR(64)   NULL,
    source_address VARCHAR(64)   NULL,
    detail         VARCHAR(1000) NULL,
    created_at     DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_user_time (user_id, created_at),
    KEY idx_audit_action_time (action, created_at),
    KEY idx_audit_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审计日志';

CREATE TABLE IF NOT EXISTS submission_status_event (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    submission_id BIGINT      NOT NULL,
    status        VARCHAR(32) NOT NULL,
    created_at    DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_sse_submission (submission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='判题状态出站事件，供 API 进程投递 SSE';
