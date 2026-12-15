-- 引擎作业（节点侧一次性作业容器）只读详情：由 node-agent 上报，控制面落库、可查询。
CREATE TABLE IF NOT EXISTS training.engine_job (
    engine_job_id    VARCHAR(255) PRIMARY KEY,       -- 节点作业 ID（单节点）或逗号分隔（多节点）
    tenant_id        BIGINT       NOT NULL DEFAULT 0,
    training_job_id  BIGINT,
    node_id          VARCHAR(128),
    image            VARCHAR(512),
    container_id     VARCHAR(128),
    status           VARCHAR(32),                    -- running/exited/created/removed...
    exit_code        INTEGER,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at       TIMESTAMPTZ,
    finished_at      TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_engine_job_training ON training.engine_job (training_job_id);
COMMENT ON TABLE training.engine_job IS '引擎作业（节点侧作业容器）只读详情，由 node-agent 上报';
