-- P-OBS：拉取过程日志（按基础镜像/任务），供详情页滚动查看
CREATE TABLE IF NOT EXISTS image_pull_log (
    id             BIGINT PRIMARY KEY,
    tenant_id      BIGINT NOT NULL DEFAULT 0,
    base_image_id  BIGINT NOT NULL,
    task_id        BIGINT,
    attempt        INTEGER NOT NULL DEFAULT 0,
    level          VARCHAR(8) NOT NULL DEFAULT 'INFO',
    message        TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_image_pull_log_base ON image_pull_log (base_image_id, id);
CREATE INDEX IF NOT EXISTS idx_image_pull_log_created ON image_pull_log (created_at);
COMMENT ON TABLE image_pull_log IS '基础镜像拉取过程日志（层复制/上传/重试/失败）';
COMMENT ON COLUMN image_pull_log.base_image_id IS '基础镜像 ID';
COMMENT ON COLUMN image_pull_log.task_id IS '拉取任务 ID';
COMMENT ON COLUMN image_pull_log.attempt IS '第几次尝试（从 1 起）';
COMMENT ON COLUMN image_pull_log.level IS '级别：INFO/WARN/ERROR';
COMMENT ON COLUMN image_pull_log.message IS '日志内容（已脱敏，不落 token）';
