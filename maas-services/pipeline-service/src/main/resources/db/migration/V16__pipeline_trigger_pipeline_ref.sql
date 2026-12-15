-- =============================================================
-- V16__pipeline_trigger_pipeline_ref.sql
-- 用途：触发器引用已定义流水线，保留配置快照以兼容存量触发器
-- =============================================================

ALTER TABLE pipeline_trigger
    ADD COLUMN pipeline_id BIGINT;

COMMENT ON COLUMN pipeline_trigger.pipeline_id IS '引用的流水线定义（pipeline_template.id）；空表示旧版自定义配置';

ALTER TABLE pipeline_trigger
    ADD CONSTRAINT fk_pipeline_trigger_pipeline
        FOREIGN KEY (pipeline_id) REFERENCES pipeline_template (id)
        ON DELETE SET NULL;

CREATE INDEX idx_pipeline_trigger_pipeline
    ON pipeline_trigger (pipeline_id);
