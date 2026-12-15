-- =============================================================
-- V8__model_asset_scan.sql
-- 用途：基模拉取后收尾——扫描任务 / 变体资产 / 事件（对齐 ADR-0013）
-- =============================================================

-- 收尾扫描任务（按 base_model + revision 一个任务）
CREATE TABLE IF NOT EXISTS model_asset_scan_task (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  base_model_id   BIGINT       NOT NULL,
  revision        VARCHAR(128) NOT NULL DEFAULT 'main',
  storage_prefix  VARCHAR(512) NOT NULL,
  status          VARCHAR(24)  NOT NULL DEFAULT 'pending',
  progress        SMALLINT     NOT NULL DEFAULT 0,
  retry_count     INT          NOT NULL DEFAULT 0,
  error_message   TEXT,
  started_at      TIMESTAMPTZ,
  finished_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by      BIGINT,
  updated_by      BIGINT,
  deleted         SMALLINT     NOT NULL DEFAULT 0,
  version         INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  model_asset_scan_task IS '基模收尾扫描任务（拉取后异步执行）';
COMMENT ON COLUMN model_asset_scan_task.status IS 'pending/running/succeeded/failed/cancelled/abandoned';
COMMENT ON COLUMN model_asset_scan_task.storage_prefix IS '扫描根前缀 s3://bucket/prefix/';

CREATE UNIQUE INDEX IF NOT EXISTS uq_model_asset_scan_active
  ON model_asset_scan_task (base_model_id, revision)
  WHERE deleted = 0 AND status IN ('pending', 'running');

-- 变体资产（每个量化/格式变体一行）
CREATE TABLE IF NOT EXISTS model_asset_variant (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  base_model_id     BIGINT       NOT NULL,
  revision          VARCHAR(128) NOT NULL DEFAULT 'main',
  variant           VARCHAR(128) NOT NULL,
  storage_prefix    VARCHAR(512) NOT NULL,
  status            VARCHAR(24)  NOT NULL DEFAULT 'pulled',
  disposition       VARCHAR(16)  NOT NULL DEFAULT 'allow',
  retry_count       INT          NOT NULL DEFAULT 0,
  architecture_json TEXT,
  quantization_json TEXT,
  license_json      TEXT,
  compatibility_json TEXT,
  security_json     TEXT,
  report_uri        VARCHAR(512),
  error_message     TEXT,
  started_at        TIMESTAMPTZ,
  finished_at       TIMESTAMPTZ,
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  model_asset_variant IS '基模变体资产（元数据/扫描/合规），见 docs/base-model-post-pull-plan.md';
COMMENT ON COLUMN model_asset_variant.variant IS '变体名：fp16/q4_k_m/awq/onnx 等（规范化小写）';
COMMENT ON COLUMN model_asset_variant.status IS 'pulled/verifying/scanning/metadata_extracting/compliance_checking/failed/ready/warn/blocked/quarantined/abandoned';
COMMENT ON COLUMN model_asset_variant.disposition IS 'allow/warn/block/quarantine';

CREATE UNIQUE INDEX IF NOT EXISTS uq_model_asset_variant
  ON model_asset_variant (base_model_id, revision, variant)
  WHERE deleted = 0;

-- 事件表（扫描任务 + 变体共用；variant 为空表示任务级）
CREATE TABLE IF NOT EXISTS model_asset_variant_event (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT      NOT NULL,
  task_id      BIGINT      NOT NULL,
  variant      VARCHAR(128),
  event        VARCHAR(64) NOT NULL,
  from_wire    VARCHAR(24),
  to_wire      VARCHAR(24),
  operator     VARCHAR(64),
  detail       TEXT,
  event_id     VARCHAR(64),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_model_asset_event_task ON model_asset_variant_event (task_id, id);
COMMENT ON TABLE  model_asset_variant_event IS '基模资产收尾事件（对齐 ADR-0013）';
COMMENT ON COLUMN model_asset_variant_event.event_id IS '幂等键';
