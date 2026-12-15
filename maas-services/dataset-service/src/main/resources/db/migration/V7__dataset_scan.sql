-- =============================================================
-- V7__dataset_scan.sql
-- 用途：数据集下载后收尾扫描——结果回填列 + 扫描任务/阶段/事件表
-- 说明：先加列（多版本血缘后续再拆 dataset_version）；表结构对齐 model_asset_scan_*
-- =============================================================

-- 数据集：收尾扫描结果回填
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_status      VARCHAR(24);
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_disposition VARCHAR(16);
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS license_json     TEXT;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS stats_json       TEXT;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS split_json       TEXT;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_report_uri  VARCHAR(512);
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scanned_at       TIMESTAMPTZ;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_acked_at    TIMESTAMPTZ;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_acked_by    BIGINT;
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS scan_ack_note    VARCHAR(255);
COMMENT ON COLUMN dataset.scan_status IS '收尾扫描状态：pending/verifying/schema_checking/stats/compliance_checking/ready/warn/blocked/failed/abandoned';
COMMENT ON COLUMN dataset.scan_disposition IS '处置：allow/warn/block/quarantine';
COMMENT ON COLUMN dataset.license_json IS '许可 JSON（declared/matchType/status/evidence/source）';
COMMENT ON COLUMN dataset.stats_json IS '统计概要 JSON（totalRows/totalBytes/groups/langs）';
COMMENT ON COLUMN dataset.split_json IS 'split 结构 JSON';
COMMENT ON COLUMN dataset.scan_report_uri IS '扫描报告 s3:// 地址';
COMMENT ON COLUMN dataset.scanned_at IS '扫描完成时间';
COMMENT ON COLUMN dataset.scan_acked_at IS '人工确认时间';
COMMENT ON COLUMN dataset.scan_acked_by IS '确认人 ID';
COMMENT ON COLUMN dataset.scan_ack_note IS '确认备注';

-- 扫描任务（数据集+版本）
CREATE TABLE IF NOT EXISTS dataset_scan_task (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  dataset_id      BIGINT       NOT NULL,
  dataset_version INT          NOT NULL DEFAULT 1,
  storage_prefix  VARCHAR(512) NOT NULL,
  status          VARCHAR(24)  NOT NULL DEFAULT 'pending',
  progress        SMALLINT     NOT NULL DEFAULT 0,
  retry_count     INT          NOT NULL DEFAULT 0,
  error_message   TEXT,
  summary_json    TEXT,
  started_at      TIMESTAMPTZ,
  finished_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by      BIGINT,
  updated_by      BIGINT,
  deleted         SMALLINT     NOT NULL DEFAULT 0,
  version         INT          NOT NULL DEFAULT 0
);
COMMENT ON COLUMN dataset_scan_task.dataset_version IS '数据集版本号';
COMMENT ON TABLE  dataset_scan_task IS '数据集收尾扫描任务（拉取/上传后异步执行）';
COMMENT ON COLUMN dataset_scan_task.status IS 'pending/running/succeeded/failed/cancelled/abandoned';
COMMENT ON COLUMN dataset_scan_task.storage_prefix IS '扫描根前缀 s3://bucket/prefix/';

CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_scan_active
  ON dataset_scan_task (dataset_id, dataset_version)
  WHERE deleted = 0 AND status IN ('pending', 'running');

-- 扫描阶段耗时（按 task+group+phase）
CREATE TABLE IF NOT EXISTS dataset_scan_stage (
  id          BIGINT PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL,
  task_id     BIGINT       NOT NULL,
  group_key   VARCHAR(128),
  phase       VARCHAR(32)  NOT NULL,
  started_at  TIMESTAMPTZ,
  finished_at TIMESTAMPTZ,
  duration_ms INT,
  detail      TEXT
);
COMMENT ON TABLE  dataset_scan_stage IS '数据集扫描阶段耗时（verifying/schema_checking/stats/compliance_checking）';
COMMENT ON COLUMN dataset_scan_stage.group_key IS 'split/文件组键';
COMMENT ON COLUMN dataset_scan_stage.phase IS '阶段';
COMMENT ON COLUMN dataset_scan_stage.duration_ms IS '阶段耗时（毫秒）';

CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_scan_stage
  ON dataset_scan_stage (task_id, group_key, phase);

-- 扫描事件（幂等 event_id）
CREATE TABLE IF NOT EXISTS dataset_scan_event (
  id         BIGINT PRIMARY KEY,
  tenant_id  BIGINT      NOT NULL,
  task_id    BIGINT,
  group_key  VARCHAR(128),
  event      VARCHAR(64) NOT NULL,
  from_wire  VARCHAR(24),
  to_wire    VARCHAR(24),
  operator   VARCHAR(64),
  detail     TEXT,
  event_id   VARCHAR(64),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE dataset_scan_event IS '数据集扫描事件（状态变更/回填，event_id 幂等）';

CREATE INDEX IF NOT EXISTS idx_dataset_scan_event_task ON dataset_scan_event (task_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_scan_event_event_id
  ON dataset_scan_event (event_id)
  WHERE event_id IS NOT NULL;
