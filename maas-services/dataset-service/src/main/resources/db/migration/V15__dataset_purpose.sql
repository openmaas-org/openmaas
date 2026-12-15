-- =============================================================
-- V15__dataset_purpose.sql
-- 用途：增加数据资产用途、泄漏分组与冻结时间
-- 说明：旧数据 purpose 为空，按“未分类”处理；不回填
-- =============================================================

ALTER TABLE dataset ADD COLUMN purpose VARCHAR(24);
ALTER TABLE dataset ADD COLUMN leakage_group VARCHAR(128);
ALTER TABLE dataset ADD COLUMN frozen_at TIMESTAMPTZ;

COMMENT ON COLUMN dataset.purpose IS '数据用途: training/calibration/golden/fidelity/regression/safety/test-fixture，可空=未分类';
COMMENT ON COLUMN dataset.leakage_group IS '泄漏分组；同组数据禁止跨校准/金标/训练切分';
COMMENT ON COLUMN dataset.frozen_at IS '冻结时间；金标/保真集冻结后不可覆盖，可空';

CREATE INDEX idx_dataset_purpose ON dataset (tenant_id, purpose) WHERE deleted = 0;
COMMENT ON INDEX idx_dataset_purpose IS '按数据用途筛选';
