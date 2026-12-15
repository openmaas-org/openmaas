-- =============================================================
-- V14__pipeline_template_version_global.sql
-- 用途：模板版本号、跨租户只读共享（GLOBAL）
-- =============================================================

ALTER TABLE pipeline_template ADD COLUMN version INT NOT NULL DEFAULT 1;
COMMENT ON COLUMN pipeline_template.version IS '模板版本号；每次更新递增';
COMMENT ON COLUMN pipeline_template.visibility IS '可见性：PRIVATE/TENANT/GLOBAL';

CREATE INDEX idx_pipeline_template_global
    ON pipeline_template (visibility, updated_at DESC);
