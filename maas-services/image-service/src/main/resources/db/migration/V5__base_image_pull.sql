-- P6.1：基础镜像目录化与按需拉取（分类/推荐/拉取进度 + 拉取任务）
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS category           VARCHAR(32);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS framework          VARCHAR(64);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS platform           VARCHAR(64);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS recommended        SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS pull_status        VARCHAR(16) NOT NULL DEFAULT 'registered';
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS progress_done_bytes  BIGINT NOT NULL DEFAULT 0;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS progress_total_bytes BIGINT NOT NULL DEFAULT 0;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS catalog_version    VARCHAR(32);
COMMENT ON COLUMN base_image.category IS '分类：os/runtime/training/inference/quant/tool';
COMMENT ON COLUMN base_image.framework IS '框架：pytorch/vllm/llama.cpp/...';
COMMENT ON COLUMN base_image.platform IS '平台：linux/amd64 等（平台集）';
COMMENT ON COLUMN base_image.recommended IS '是否推荐入门集';
COMMENT ON COLUMN base_image.pull_status IS '拉取状态：registered/queued/pulling/mirrored/failed/cancelled';
COMMENT ON COLUMN base_image.catalog_version IS '目录版本（随发行版）';

CREATE TABLE IF NOT EXISTS image_pull_task (
    id             BIGINT PRIMARY KEY,
    tenant_id      BIGINT NOT NULL DEFAULT 0,
    base_image_id  BIGINT NOT NULL,
    batch_id       VARCHAR(64),
    status         VARCHAR(16) NOT NULL DEFAULT 'pending',
    total_bytes    BIGINT NOT NULL DEFAULT 0,
    done_bytes     BIGINT NOT NULL DEFAULT 0,
    error_message  TEXT,
    attempts       INTEGER NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at     TIMESTAMPTZ,
    finished_at    TIMESTAMPTZ,
    deleted        SMALLINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_image_pull_task_status ON image_pull_task (status);
CREATE INDEX IF NOT EXISTS idx_image_pull_task_base ON image_pull_task (base_image_id);
COMMENT ON TABLE image_pull_task IS '基础镜像拉取任务（异步、可批量、含进度）';
