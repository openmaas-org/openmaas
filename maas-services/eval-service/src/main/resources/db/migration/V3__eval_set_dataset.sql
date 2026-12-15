-- =============================================================
-- V3__eval_set_dataset.sql
-- 用途：金标集关联平台数据集资产
-- 说明：旧数据为空，继续使用 storage_uri；新数据应优先绑定 dataset_id
-- =============================================================

ALTER TABLE eval_set ADD COLUMN dataset_id BIGINT;

COMMENT ON COLUMN eval_set.dataset_id IS '逻辑引用 dataset.id；新金标集应绑定，旧数据可空';

CREATE INDEX idx_eval_set_dataset ON eval_set (dataset_id) WHERE deleted = 0;
COMMENT ON INDEX idx_eval_set_dataset IS '按平台数据集反查金标集';
