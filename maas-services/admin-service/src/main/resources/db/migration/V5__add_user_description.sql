-- 用户描述字段（管理面板编辑所需）
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS description VARCHAR(255);
COMMENT ON COLUMN sys_user.description IS '用户描述/备注';
