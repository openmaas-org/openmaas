-- =============================================================
-- V8__dataset_provenance.sql
-- 用途：数据集溯源（下载来源/版本/时间/校验和）
-- =============================================================
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS provenance_json TEXT;
COMMENT ON COLUMN dataset.provenance_json IS '溯源 JSON（source/repoId/revision/url/downloadedAt/checksum）';
