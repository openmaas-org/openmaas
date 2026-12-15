-- 规约历史版本（回滚/对比）
CREATE TABLE IF NOT EXISTS image_spec_history (
    id           BIGINT PRIMARY KEY,
    tenant_id    BIGINT NOT NULL,
    spec_id      BIGINT NOT NULL,
    name         VARCHAR(63) NOT NULL,
    description  VARCHAR(512),
    labels_json  TEXT,
    spec_json    TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by   BIGINT,
    deleted      SMALLINT NOT NULL DEFAULT 0,
    version      INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_image_spec_history_spec ON image_spec_history (spec_id) WHERE deleted = 0;
COMMENT ON TABLE  image_spec_history           IS '镜像规约历史版本（回滚/对比）';
COMMENT ON COLUMN image_spec_history.spec_id   IS '所属规约 ID';
COMMENT ON COLUMN image_spec_history.spec_json IS '该版本规约 JSON 快照';
