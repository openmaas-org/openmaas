-- =============================================================
-- V11__widen_component_tag.sql
-- 用途：组件 tag 列扩容；历史数据可能包含 tag@sha256:... 形式
-- =============================================================

ALTER TABLE node.node_component ALTER COLUMN tag TYPE VARCHAR(128);
COMMENT ON COLUMN node.node_component.tag IS '组件版本 tag（不含 digest；digest 存 image_digest）';
