-- 组件升级回滚：记录上一版本镜像/标签
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS prev_image VARCHAR(256);
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS prev_tag VARCHAR(128);
COMMENT ON COLUMN node_component.prev_image IS '上一版本镜像（用于回滚）';
COMMENT ON COLUMN node_component.prev_tag IS '上一版本标签';
