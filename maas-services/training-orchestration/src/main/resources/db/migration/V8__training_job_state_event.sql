-- 训练任务状态事件审计（ADR-0009 P5）
CREATE TABLE IF NOT EXISTS training_job_state_event (
    id         BIGINT PRIMARY KEY,
    tenant_id  BIGINT NOT NULL,
    job_id     BIGINT NOT NULL,
    from_state VARCHAR(16),
    to_state   VARCHAR(16) NOT NULL,
    reason     VARCHAR(64),
    actor      VARCHAR(64),
    attempt    INTEGER,
    idem_key   VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_tj_state_event_idem ON training_job_state_event (idem_key);
CREATE INDEX IF NOT EXISTS idx_tj_state_event_job ON training_job_state_event (tenant_id, job_id, id);
COMMENT ON TABLE training_job_state_event IS '训练任务状态转换审计（ADR-0009 P5）';
COMMENT ON COLUMN training_job_state_event.idem_key IS '幂等键：jobId:from:to:attempt';
