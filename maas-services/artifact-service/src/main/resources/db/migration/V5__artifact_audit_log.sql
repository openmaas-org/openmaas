-- =============================================================
-- V5__artifact_audit_log.sql
-- 用途：制品阶段晋级/模型卡/评测回写审计轨迹。
-- =============================================================

CREATE TABLE artifact_audit_log (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL,
  artifact_id  BIGINT       NOT NULL,
  action       VARCHAR(32)  NOT NULL,
  from_stage   VARCHAR(16),
  to_stage     VARCHAR(16),
  from_status  VARCHAR(16),
  to_status    VARCHAR(16),
  actor        VARCHAR(128),
  detail_json  JSONB,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  artifact_audit_log IS '制品操作审计；记录晋级、模型卡、评测回写等关键动作';
COMMENT ON COLUMN artifact_audit_log.id          IS '主键，雪花 ID';
COMMENT ON COLUMN artifact_audit_log.tenant_id   IS '租户 ID，所有查询强制过滤';
COMMENT ON COLUMN artifact_audit_log.artifact_id IS '制品 ID';
COMMENT ON COLUMN artifact_audit_log.action      IS '动作: PROMOTE/MODEL_CARD_UPDATE/EVAL_SUMMARY_UPDATE';
COMMENT ON COLUMN artifact_audit_log.from_stage  IS '变更前阶段，可空';
COMMENT ON COLUMN artifact_audit_log.to_stage    IS '变更后阶段，可空';
COMMENT ON COLUMN artifact_audit_log.from_status IS '变更前状态，可空';
COMMENT ON COLUMN artifact_audit_log.to_status   IS '变更后状态，可空';
COMMENT ON COLUMN artifact_audit_log.actor       IS '操作人（用户 ID/用户名/system）';
COMMENT ON COLUMN artifact_audit_log.detail_json IS '动作补充信息 JSONB';
COMMENT ON COLUMN artifact_audit_log.created_at  IS '操作时间';

CREATE INDEX idx_artifact_audit_artifact
  ON artifact_audit_log (tenant_id, artifact_id, created_at DESC);
COMMENT ON INDEX idx_artifact_audit_artifact IS '按制品倒序查询审计轨迹';
