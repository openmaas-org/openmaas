-- =============================================================
-- V6__inference_endpoint_log.sql
-- 用途：推理端点运行日志持久化（Redis 实时推送，DB 负责回放/重启后查看）
-- 保留：默认 7 天 / 每端点 200k 行，由清理任务回收
-- =============================================================

CREATE TABLE inference_endpoint_log (
  id          BIGINT PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL,
  endpoint_id BIGINT       NOT NULL,
  task_id     VARCHAR(64),
  ts          TIMESTAMPTZ  NOT NULL DEFAULT now(),
  level       VARCHAR(16)  NOT NULL DEFAULT 'INFO',
  message     TEXT         NOT NULL
);

COMMENT ON TABLE inference_endpoint_log IS '推理端点运行日志（持久化，供详情页回放与排障）';
COMMENT ON COLUMN inference_endpoint_log.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_endpoint_log.tenant_id IS '租户 ID';
COMMENT ON COLUMN inference_endpoint_log.endpoint_id IS '推理端点 ID';
COMMENT ON COLUMN inference_endpoint_log.task_id IS '运行时任务 ID';
COMMENT ON COLUMN inference_endpoint_log.ts IS '日志时间';
COMMENT ON COLUMN inference_endpoint_log.level IS '日志级别：DEBUG/INFO/WARN/ERROR';
COMMENT ON COLUMN inference_endpoint_log.message IS '日志内容（超长截断；禁止记录 prompt/回复/密钥）';

CREATE INDEX idx_inference_endpoint_log_endpoint
  ON inference_endpoint_log (endpoint_id, id DESC);
COMMENT ON INDEX idx_inference_endpoint_log_endpoint IS '按端点回放最近日志';
CREATE INDEX idx_inference_endpoint_log_ts
  ON inference_endpoint_log (ts);
COMMENT ON INDEX idx_inference_endpoint_log_ts IS '按时间清理过期日志';
