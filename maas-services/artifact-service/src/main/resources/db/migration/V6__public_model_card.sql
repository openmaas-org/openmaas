-- =============================================================
-- V6__public_model_card.sql
-- 用途：公开 Model Card、公开状态与导出快照。
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS public_model_card_json JSONB;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_status VARCHAR(16) NOT NULL DEFAULT 'draft';
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_target VARCHAR(16);
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_updated_at TIMESTAMPTZ;

COMMENT ON COLUMN model_artifact.public_model_card_json IS '公开 Model Card（受控投影，不含内部信息）';
COMMENT ON COLUMN model_artifact.publication_status IS '公开状态: draft/ready/exported/published';
COMMENT ON COLUMN model_artifact.publication_target IS '最近导出目标: huggingface/modelscope';
COMMENT ON COLUMN model_artifact.publication_updated_at IS '公开状态最近更新时间';

CREATE TABLE artifact_publication (
  id                   BIGINT PRIMARY KEY,
  tenant_id            BIGINT       NOT NULL,
  artifact_id          BIGINT       NOT NULL,
  target               VARCHAR(16)  NOT NULL,
  status               VARCHAR(16)  NOT NULL DEFAULT 'exported',
  public_card_json     JSONB,
  preflight_json       JSONB,
  snapshot_json        JSONB,
  actor                VARCHAR(128),
  created_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  artifact_publication IS '制品公开发布快照；每次导出追加，不可修改';
COMMENT ON COLUMN artifact_publication.id               IS '主键，雪花 ID';
COMMENT ON COLUMN artifact_publication.tenant_id        IS '租户 ID';
COMMENT ON COLUMN artifact_publication.artifact_id      IS '制品 ID';
COMMENT ON COLUMN artifact_publication.target           IS '导出目标: huggingface/modelscope';
COMMENT ON COLUMN artifact_publication.status           IS '状态: exported/published';
COMMENT ON COLUMN artifact_publication.public_card_json IS '导出时公开卡快照';
COMMENT ON COLUMN artifact_publication.preflight_json   IS '导出时预检结果';
COMMENT ON COLUMN artifact_publication.snapshot_json    IS 'README/元数据导出快照';
COMMENT ON COLUMN artifact_publication.actor            IS '操作人';
COMMENT ON COLUMN artifact_publication.created_at       IS '导出时间';

CREATE INDEX idx_artifact_publication_artifact
  ON artifact_publication (tenant_id, artifact_id, created_at DESC);
COMMENT ON INDEX idx_artifact_publication_artifact IS '按制品倒序查询导出记录';
