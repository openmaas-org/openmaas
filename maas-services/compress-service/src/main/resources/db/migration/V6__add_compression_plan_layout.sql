-- 画布布局：按 stepKey 保存节点坐标，重开草稿时恢复画布位置。
ALTER TABLE compression_plan ADD COLUMN IF NOT EXISTS layout_json JSONB;
COMMENT ON COLUMN compression_plan.layout_json IS '画布布局 {positions:{stepKey:{x,y}}}';
