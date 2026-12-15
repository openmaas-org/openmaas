-- 数据集布局（模态/格式之外的形态）：single/dir/shard/manifest；仅加列，向后兼容
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS layout varchar(16);

COMMENT ON COLUMN dataset.layout IS '数据布局: single/dir/shard/manifest（空=未知）';
