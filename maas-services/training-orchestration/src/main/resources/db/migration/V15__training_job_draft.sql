-- =============================================================
-- V15__training_job_draft.sql
-- 用途：训练创建向导服务端草稿（跨端同步：换电脑也能继续编辑）。
-- 说明：每个 (tenant_id, owner_id) 保留一份“当前草稿”；payload_json 存向导表单 JSON。
-- =============================================================

CREATE TABLE IF NOT EXISTS training_job_draft (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL,
  owner_id     VARCHAR(64)  NOT NULL,
  payload_json TEXT         NOT NULL,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by   BIGINT,
  updated_by   BIGINT,
  deleted      SMALLINT     NOT NULL DEFAULT 0,
  version      INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  training_job_draft IS '训练创建向导服务端草稿（每人一份，跨端同步）';
COMMENT ON COLUMN training_job_draft.owner_id     IS '所有者（用户 ID，来自 X-User-Id）';
COMMENT ON COLUMN training_job_draft.payload_json IS '向导表单 JSON（WizardForm）';

CREATE UNIQUE INDEX IF NOT EXISTS uq_training_job_draft_owner
  ON training_job_draft (tenant_id, owner_id) WHERE deleted = 0;
COMMENT ON INDEX uq_training_job_draft_owner IS '同租户下每用户唯一草稿';
