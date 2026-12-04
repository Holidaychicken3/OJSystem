-- S6 学生端迁移（可重复执行）
-- 判题进程与 API 进程分离，状态变化通过出站事件表跨进程投递。

CREATE TABLE IF NOT EXISTS submission_status_event (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    submission_id BIGINT      NOT NULL,
    status        VARCHAR(32) NOT NULL,
    created_at    DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_sse_submission (submission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='判题状态出站事件，供 API 进程投递 SSE';
