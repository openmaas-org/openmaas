-- P5.4：镜像内容扫描任务（builder 执行构件/漏洞扫描）
CREATE TABLE IF NOT EXISTS image_inspect_task (
    id            BIGINT PRIMARY KEY,
    tenant_id     BIGINT NOT NULL DEFAULT 0,
    subject_type  VARCHAR(16) NOT NULL,
    subject_id    BIGINT NOT NULL,
    repository    VARCHAR(256) NOT NULL,
    reference     VARCHAR(96) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'pending',
    node_id       VARCHAR(64),
    error_message TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    deleted       SMALLINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_image_inspect_status ON image_inspect_task (status);
COMMENT ON TABLE image_inspect_task IS '镜像内容扫描任务（构件/漏洞，builder 执行）';
