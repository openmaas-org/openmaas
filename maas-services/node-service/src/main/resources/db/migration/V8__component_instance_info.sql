-- 组件实例信息与事件原因
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS volumes_json      TEXT;
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS restart_policy    VARCHAR(32);
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS image_digest      VARCHAR(80);
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS image_platform    VARCHAR(64);
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS last_started_at   TIMESTAMPTZ;
ALTER TABLE node_component ADD COLUMN IF NOT EXISTS health            VARCHAR(32);
ALTER TABLE node_component_event ADD COLUMN IF NOT EXISTS reason      VARCHAR(512);
COMMENT ON COLUMN node_component.volumes_json IS '挂载卷（JSON）';
COMMENT ON COLUMN node_component.restart_policy IS '重启策略';
COMMENT ON COLUMN node_component.image_digest IS '运行镜像 digest';
COMMENT ON COLUMN node_component.image_platform IS '运行镜像平台';
COMMENT ON COLUMN node_component.last_started_at IS '容器启动时间';
COMMENT ON COLUMN node_component.health IS '健康状态';
COMMENT ON COLUMN node_component_event.reason IS '变更/失败原因';
