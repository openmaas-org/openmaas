-- =============================================================
-- V11__imagegen_progress_snapshot.sql
-- 用途：图像生成任务进度持久化与过程快照
-- 关联：ADR-0018 / 2026-10-22 图像生成进度与快照
-- =============================================================

ALTER TABLE imagegen_task
  ADD COLUMN progress           INT          NOT NULL DEFAULT 0,
  ADD COLUMN phase              VARCHAR(24),
  ADD COLUMN current_step       INT,
  ADD COLUMN total_steps        INT,
  ADD COLUMN eta_seconds        INT,
  ADD COLUMN snapshot_enabled   BOOLEAN      NOT NULL DEFAULT false,
  ADD COLUMN snapshot_interval_steps INT,
  ADD COLUMN snapshot_count     INT          NOT NULL DEFAULT 0,
  ADD COLUMN latest_snapshot_id BIGINT,
  ADD COLUMN latest_snapshot_step INT,
  ADD COLUMN latest_snapshot_key VARCHAR(512);

COMMENT ON COLUMN imagegen_task.progress IS '阶段内进度百分比 0-100';
COMMENT ON COLUMN imagegen_task.phase IS '当前阶段：loading/running/postprocessing';
COMMENT ON COLUMN imagegen_task.current_step IS '当前采样步（从 1 开始）';
COMMENT ON COLUMN imagegen_task.total_steps IS '总采样步数';
COMMENT ON COLUMN imagegen_task.eta_seconds IS '预计剩余秒数';
COMMENT ON COLUMN imagegen_task.snapshot_enabled IS '任务是否开启过程快照';
COMMENT ON COLUMN imagegen_task.snapshot_interval_steps IS '快照间隔步数；空=按总步数自动';
COMMENT ON COLUMN imagegen_task.snapshot_count IS '已生成过程快照数';
COMMENT ON COLUMN imagegen_task.latest_snapshot_id IS '最新过程快照 ID';
COMMENT ON COLUMN imagegen_task.latest_snapshot_step IS '最新过程快照步数';
COMMENT ON COLUMN imagegen_task.latest_snapshot_key IS '最新过程快照 MinIO key';

CREATE TABLE imagegen_task_snapshot (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL,
  task_id      BIGINT       NOT NULL,
  step         INT          NOT NULL,
  total_steps  INT          NOT NULL,
  bucket       VARCHAR(128) NOT NULL,
  object_key   VARCHAR(512) NOT NULL,
  checksum     VARCHAR(64),
  size_bytes   BIGINT,
  trigger_type VARCHAR(16)  NOT NULL DEFAULT 'interval',
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE imagegen_task_snapshot IS '图像生成过程快照；中间 latents 解码后上传 MinIO';
COMMENT ON COLUMN imagegen_task_snapshot.id IS '主键，雪花 ID';
COMMENT ON COLUMN imagegen_task_snapshot.tenant_id IS '租户 ID';
COMMENT ON COLUMN imagegen_task_snapshot.task_id IS '图像生成任务 ID';
COMMENT ON COLUMN imagegen_task_snapshot.step IS '快照对应采样步（从 1 开始）';
COMMENT ON COLUMN imagegen_task_snapshot.total_steps IS '任务总采样步数';
COMMENT ON COLUMN imagegen_task_snapshot.bucket IS 'MinIO 桶';
COMMENT ON COLUMN imagegen_task_snapshot.object_key IS 'MinIO 对象 key';
COMMENT ON COLUMN imagegen_task_snapshot.checksum IS 'PNG sha256';
COMMENT ON COLUMN imagegen_task_snapshot.size_bytes IS 'PNG 字节数';
COMMENT ON COLUMN imagegen_task_snapshot.trigger_type IS '快照触发：interval/manual';
COMMENT ON COLUMN imagegen_task_snapshot.created_at IS '创建时间';

CREATE UNIQUE INDEX uk_imagegen_snapshot_task_step
  ON imagegen_task_snapshot (task_id, step);
COMMENT ON INDEX uk_imagegen_snapshot_task_step IS '同一任务同一步只保留一张快照';

CREATE INDEX idx_imagegen_snapshot_task
  ON imagegen_task_snapshot (tenant_id, task_id, step);
COMMENT ON INDEX idx_imagegen_snapshot_task IS '按任务查询快照';
