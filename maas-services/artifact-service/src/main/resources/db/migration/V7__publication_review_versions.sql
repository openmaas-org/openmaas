-- =============================================================
-- V7__publication_review_versions.sql
-- 用途：公开卡审批状态、版本历史与回滚。
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_submitted_by VARCHAR(128);
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_submitted_at TIMESTAMPTZ;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_reviewed_by VARCHAR(128);
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_reviewed_at TIMESTAMPTZ;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_review_note TEXT;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_version INT NOT NULL DEFAULT 0;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_published_at TIMESTAMPTZ;

COMMENT ON COLUMN model_artifact.publication_status IS '公开状态: draft/pending_approval/approved/rejected/exported/published';
COMMENT ON COLUMN model_artifact.publication_submitted_by IS '提交审批人';
COMMENT ON COLUMN model_artifact.publication_submitted_at IS '提交审批时间';
COMMENT ON COLUMN model_artifact.publication_reviewed_by IS '审批人（同意或驳回）';
COMMENT ON COLUMN model_artifact.publication_reviewed_at IS '审批时间';
COMMENT ON COLUMN model_artifact.publication_review_note IS '审批意见/驳回原因';
COMMENT ON COLUMN model_artifact.publication_version IS '公开卡当前版本号';
COMMENT ON COLUMN model_artifact.publication_published_at IS '标记已发布时间';

CREATE TABLE artifact_public_card_version (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  artifact_id       BIGINT       NOT NULL,
  version_no        INT          NOT NULL,
  public_card_json  JSONB        NOT NULL,
  status            VARCHAR(16),
  actor             VARCHAR(128),
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  artifact_public_card_version IS '公开卡版本历史；保存/回滚追加版本';
COMMENT ON COLUMN artifact_public_card_version.version_no IS '版本号，同一制品递增';
COMMENT ON COLUMN artifact_public_card_version.public_card_json IS '版本快照';
COMMENT ON COLUMN artifact_public_card_version.status IS '保存时公开状态';
COMMENT ON COLUMN artifact_public_card_version.actor IS '操作人';

CREATE UNIQUE INDEX uq_artifact_public_version
  ON artifact_public_card_version (tenant_id, artifact_id, version_no);
CREATE INDEX idx_artifact_public_version
  ON artifact_public_card_version (tenant_id, artifact_id, version_no DESC);
