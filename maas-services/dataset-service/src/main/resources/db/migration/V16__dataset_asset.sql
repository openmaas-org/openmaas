-- =============================================================
-- V16__dataset_asset.sql
-- 用途：拆分逻辑数据资产与不可变数据版本
-- 说明：dataset.id 继续作为版本 ID；asset_id 为稳定逻辑资产 ID；旧数据按 name 回填
-- =============================================================

CREATE TABLE dataset_asset (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  name              VARCHAR(128) NOT NULL,
  display_name      VARCHAR(128),
  purpose           VARCHAR(24),
  owner             VARCHAR(128),
  description       TEXT,
  access_level      VARCHAR(24)  NOT NULL DEFAULT 'internal',
  status            VARCHAR(16)  NOT NULL DEFAULT 'active',
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE dataset_asset IS '逻辑数据资产；同一资产下可有多个不可变版本';
COMMENT ON COLUMN dataset_asset.id IS '主键；逻辑资产 ID';
COMMENT ON COLUMN dataset_asset.tenant_id IS '租户 ID';
COMMENT ON COLUMN dataset_asset.name IS '稳定 slug；创建后不可改名，不包含版本号';
COMMENT ON COLUMN dataset_asset.display_name IS '人类可读名称，可修改';
COMMENT ON COLUMN dataset_asset.purpose IS '用途: source/calibration/golden/fidelity/regression/safety/training/knowledge/test-fixture';
COMMENT ON COLUMN dataset_asset.owner IS '数据 owner';
COMMENT ON COLUMN dataset_asset.description IS '描述';
COMMENT ON COLUMN dataset_asset.access_level IS '访问级别: internal/safety-sealed';
COMMENT ON COLUMN dataset_asset.status IS '状态: active/archived';
COMMENT ON COLUMN dataset_asset.deleted IS '软删标记';
COMMENT ON COLUMN dataset_asset.version IS '乐观锁版本';

CREATE UNIQUE INDEX uq_dataset_asset_name ON dataset_asset (tenant_id, name) WHERE deleted = 0;
COMMENT ON INDEX uq_dataset_asset_name IS '同租户逻辑资产 name 唯一';

ALTER TABLE dataset ADD COLUMN asset_id BIGINT;
ALTER TABLE dataset ADD COLUMN display_name VARCHAR(128);
ALTER TABLE dataset ADD COLUMN release_status VARCHAR(16) NOT NULL DEFAULT 'draft';
ALTER TABLE dataset ADD COLUMN released_at TIMESTAMPTZ;
ALTER TABLE dataset ADD COLUMN withdrawn_at TIMESTAMPTZ;
ALTER TABLE dataset ADD COLUMN withdrawn_reason TEXT;
ALTER TABLE dataset ADD COLUMN superseded_by_version_id BIGINT;
ALTER TABLE dataset ADD COLUMN manifest_checksum VARCHAR(128);

COMMENT ON COLUMN dataset.asset_id IS '逻辑资产 ID（dataset_asset.id）';
COMMENT ON COLUMN dataset.display_name IS '人类可读版本名称，可空';
COMMENT ON COLUMN dataset.release_status IS '发布状态: draft/released/withdrawn/archived';
COMMENT ON COLUMN dataset.released_at IS '发布时间，可空';
COMMENT ON COLUMN dataset.withdrawn_at IS '撤回时间，可空';
COMMENT ON COLUMN dataset.withdrawn_reason IS '撤回原因，可空';
COMMENT ON COLUMN dataset.superseded_by_version_id IS '被哪个版本替代，可空';
COMMENT ON COLUMN dataset.manifest_checksum IS 'manifest SHA-256，可空';

INSERT INTO dataset_asset (id, tenant_id, name, display_name, purpose, description, access_level, status, created_at, updated_at)
SELECT MIN(d.id), d.tenant_id, d.name, NULL, MAX(d.purpose), NULL, 'internal', 'active', MIN(d.created_at), MAX(d.updated_at)
FROM dataset d
GROUP BY d.tenant_id, d.name
ON CONFLICT DO NOTHING;

UPDATE dataset d
SET asset_id = a.id
FROM dataset_asset a
WHERE d.tenant_id = a.tenant_id AND d.name = a.name;

UPDATE dataset
SET release_status = CASE
  WHEN status = 'archived' THEN 'archived'
  WHEN status = 'available' AND purpose IS DISTINCT FROM 'test-fixture' THEN 'released'
  ELSE 'draft'
END
WHERE release_status = 'draft';

UPDATE dataset SET released_at = updated_at WHERE release_status = 'released' AND released_at IS NULL;

ALTER TABLE dataset ALTER COLUMN asset_id SET NOT NULL;

CREATE UNIQUE INDEX uq_dataset_asset_version ON dataset (tenant_id, asset_id, version) WHERE deleted = 0;
COMMENT ON INDEX uq_dataset_asset_version IS '同资产下版本号唯一';
CREATE INDEX idx_dataset_asset ON dataset (tenant_id, asset_id) WHERE deleted = 0;
COMMENT ON INDEX idx_dataset_asset IS '按逻辑资产查询版本';
