-- 跨节点断点：blob 上传会话（按目标 registry/repository/digest，全局可续）
CREATE TABLE IF NOT EXISTS image_blob_upload (
    id          BIGINT PRIMARY KEY,
    tenant_id   BIGINT NOT NULL DEFAULT 0,
    registry    VARCHAR(256) NOT NULL,
    repository  VARCHAR(256) NOT NULL,
    digest      VARCHAR(80)  NOT NULL,
    location    TEXT,
    offset_bytes BIGINT NOT NULL DEFAULT 0,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_image_blob_upload ON image_blob_upload (registry, repository, digest);
CREATE INDEX IF NOT EXISTS idx_image_blob_upload_updated ON image_blob_upload (updated_at);
COMMENT ON TABLE image_blob_upload IS 'OCI blob 分块上传会话（跨节点断点续传）';
COMMENT ON COLUMN image_blob_upload.registry IS '目标 registry 基址';
COMMENT ON COLUMN image_blob_upload.repository IS '目标仓库';
COMMENT ON COLUMN image_blob_upload.digest IS 'blob 摘要';
COMMENT ON COLUMN image_blob_upload.location IS 'registry 返回的上传 URL';
COMMENT ON COLUMN image_blob_upload.offset_bytes IS '已上传字节偏移';

-- 任务观测：当前 blob 与偏移（可选，便于界面展示）
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS blob_digest VARCHAR(80);
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS blob_offset BIGINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN image_pull_task.blob_digest IS '当前复制的 blob 摘要';
COMMENT ON COLUMN image_pull_task.blob_offset IS '当前 blob 已复制字节';
