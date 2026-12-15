-- =============================================================
-- V10__publication_fast_lane.sql
-- 用途：记录快速发布通道、来源快照与数据来源声明。
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_lane VARCHAR(16);
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS publication_provenance_json JSONB;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS fast_lane_attested_by VARCHAR(128);
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS fast_lane_attested_at TIMESTAMPTZ;

COMMENT ON COLUMN model_artifact.publication_lane IS '最近公开发布通道: fast/standard';
COMMENT ON COLUMN model_artifact.publication_provenance_json IS '快速通道来源快照（基座/许可/压缩参数/校准集）';
COMMENT ON COLUMN model_artifact.fast_lane_attested_by IS '快速通道数据来源声明人';
COMMENT ON COLUMN model_artifact.fast_lane_attested_at IS '快速通道声明时间';
