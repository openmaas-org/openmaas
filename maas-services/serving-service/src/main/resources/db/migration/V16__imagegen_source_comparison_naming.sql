-- P0 语义纠偏：imagegen_task_source 中 reference_* 实际表示“来源对照图”，统一改为 comparison_*
ALTER TABLE imagegen_task_source RENAME COLUMN reference_bucket TO comparison_bucket;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_key TO comparison_key;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_content_type TO comparison_content_type;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_checksum TO comparison_checksum;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_size_bytes TO comparison_size_bytes;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_width TO comparison_width;
ALTER TABLE imagegen_task_source RENAME COLUMN reference_height TO comparison_height;
ALTER TABLE imagegen_task_source RENAME COLUMN status TO comparison_status;
ALTER TABLE imagegen_task_source RENAME COLUMN fetched_at TO comparison_fetched_at;

COMMENT ON COLUMN imagegen_task_source.comparison_bucket IS '来源对照图 MinIO 桶；仅用于对比，不参与生成';
COMMENT ON COLUMN imagegen_task_source.comparison_key IS '来源对照图 MinIO 对象 key；仅用于对比，不参与生成';
COMMENT ON COLUMN imagegen_task_source.comparison_content_type IS '来源对照图 MIME：image/jpeg,image/png,image/webp';
COMMENT ON COLUMN imagegen_task_source.comparison_checksum IS '来源对照图 sha256';
COMMENT ON COLUMN imagegen_task_source.comparison_size_bytes IS '来源对照图字节数';
COMMENT ON COLUMN imagegen_task_source.comparison_width IS '来源对照图宽度（可空）';
COMMENT ON COLUMN imagegen_task_source.comparison_height IS '来源对照图高度（可空）';
COMMENT ON COLUMN imagegen_task_source.comparison_status IS '来源对照图状态：none/pending/ready/failed';
COMMENT ON COLUMN imagegen_task_source.comparison_fetched_at IS '来源对照图导入/上传完成时间';
