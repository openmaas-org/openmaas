-- 组件特权标志（受控：仅 buildkit 角色允许，服务端白名单校验）。
ALTER TABLE node.node_component ADD COLUMN IF NOT EXISTS privileged BOOLEAN NOT NULL DEFAULT FALSE;
COMMENT ON COLUMN node.node_component.privileged IS '是否特权容器（仅 buildkit 角色允许；受控字段）';
