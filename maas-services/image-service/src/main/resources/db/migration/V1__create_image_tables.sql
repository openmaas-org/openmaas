-- image-service P1（ADR-0010）：规约 / 基础镜像目录 / 构建任务 / 构建事件 / 镜像产物
CREATE TABLE IF NOT EXISTS image_spec (
    id           BIGINT PRIMARY KEY,
    tenant_id    BIGINT NOT NULL,
    name         VARCHAR(63) NOT NULL,
    description  VARCHAR(512),
    labels_json  TEXT,
    spec_json    TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ,
    created_by   BIGINT,
    updated_by   BIGINT,
    deleted      SMALLINT NOT NULL DEFAULT 0,
    version      INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_image_spec_tenant_name ON image_spec (tenant_id, name) WHERE deleted = 0;
COMMENT ON TABLE image_spec IS '镜像构建规约（ImageSpec，ADR-0010）';

CREATE TABLE IF NOT EXISTS base_image (
    id           BIGINT PRIMARY KEY,
    name         VARCHAR(256) NOT NULL,
    digest       VARCHAR(80) NOT NULL,
    size_bytes   BIGINT,
    description  VARCHAR(512),
    labels_json  TEXT,
    source       VARCHAR(16),
    license      VARCHAR(64),
    last_updated VARCHAR(32),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_base_image_name ON base_image (name);
COMMENT ON TABLE base_image IS '基础镜像目录（仅 digest 指针，不存镜像）';

CREATE TABLE IF NOT EXISTS build_task (
    id                BIGINT PRIMARY KEY,
    tenant_id         BIGINT NOT NULL,
    spec_id           BIGINT,
    spec_json         TEXT,
    status            VARCHAR(16) NOT NULL,
    node_id           VARCHAR(64),
    progress          INTEGER NOT NULL DEFAULT 0,
    phase             VARCHAR(32),
    image_repository  VARCHAR(256),
    image_digest      VARCHAR(80),
    image_size_bytes  BIGINT,
    error_code        VARCHAR(64),
    error_message     TEXT,
    retry_count       INTEGER NOT NULL DEFAULT 0,
    max_retries       INTEGER NOT NULL DEFAULT 3,
    submitted_at      TIMESTAMPTZ,
    started_at        TIMESTAMPTZ,
    finished_at       TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ,
    created_by        BIGINT,
    updated_by        BIGINT,
    deleted           SMALLINT NOT NULL DEFAULT 0,
    version           INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_build_task_status ON build_task (status);
COMMENT ON TABLE build_task IS '镜像构建任务（pending/running/succeeded/failed/cancelled）';

CREATE TABLE IF NOT EXISTS build_task_event (
    id         BIGINT PRIMARY KEY,
    tenant_id  BIGINT NOT NULL,
    build_id   BIGINT NOT NULL,
    type       VARCHAR(16) NOT NULL,
    payload    TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_build_task_event_build ON build_task_event (tenant_id, build_id, id);
COMMENT ON TABLE build_task_event IS '镜像构建事件（build-event.schema.json）';

CREATE TABLE IF NOT EXISTS image_artifact (
    id              BIGINT PRIMARY KEY,
    tenant_id       BIGINT NOT NULL,
    build_id        BIGINT,
    repository      VARCHAR(256) NOT NULL,
    digest          VARCHAR(80) NOT NULL,
    platforms_json  TEXT,
    size_bytes      BIGINT,
    labels_json     TEXT,
    built_at        TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted         SMALLINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_image_artifact_digest ON image_artifact (tenant_id, repository, digest) WHERE deleted = 0;
COMMENT ON TABLE image_artifact IS '已构建镜像产物';
