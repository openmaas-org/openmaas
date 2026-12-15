-- 图像生成任务来源与参考图（P0：来源 URL + 参考图副本 + 对比）
CREATE TABLE imagegen_task_source (
  task_id                BIGINT       PRIMARY KEY,
  tenant_id              BIGINT       NOT NULL,
  source_url             TEXT,
  source_domain          VARCHAR(255),
  source_title           VARCHAR(256),
  reference_bucket       VARCHAR(128),
  reference_key          VARCHAR(512),
  reference_content_type VARCHAR(64),
  reference_checksum     VARCHAR(80),
  reference_size_bytes   BIGINT,
  reference_width        INT,
  reference_height       INT,
  status                 VARCHAR(16)  NOT NULL DEFAULT 'none',
  error_message          VARCHAR(512),
  fetched_at             TIMESTAMPTZ,
  created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  imagegen_task_source IS '图像生成任务来源与参考图；每个任务最多一条';
COMMENT ON COLUMN imagegen_task_source.task_id IS '图像生成任务 ID（一对一，逻辑引用 imagegen_task.id）';
COMMENT ON COLUMN imagegen_task_source.tenant_id IS '租户 ID';
COMMENT ON COLUMN imagegen_task_source.source_url IS '用户提供的来源网页/图片 URL';
COMMENT ON COLUMN imagegen_task_source.source_domain IS '来源域名（展示/筛选）';
COMMENT ON COLUMN imagegen_task_source.source_title IS '来源标题（可空）';
COMMENT ON COLUMN imagegen_task_source.reference_bucket IS '参考图 MinIO 桶';
COMMENT ON COLUMN imagegen_task_source.reference_key IS '参考图 MinIO 对象 key';
COMMENT ON COLUMN imagegen_task_source.reference_content_type IS '参考图 MIME：image/jpeg,image/png,image/webp';
COMMENT ON COLUMN imagegen_task_source.reference_checksum IS '参考图 sha256';
COMMENT ON COLUMN imagegen_task_source.reference_size_bytes IS '参考图字节数';
COMMENT ON COLUMN imagegen_task_source.reference_width IS '参考图宽度（可空）';
COMMENT ON COLUMN imagegen_task_source.reference_height IS '参考图高度（可空）';
COMMENT ON COLUMN imagegen_task_source.status IS '参考图状态：none/pending/ready/failed';
COMMENT ON COLUMN imagegen_task_source.error_message IS '参考图导入失败原因（脱敏）';
COMMENT ON COLUMN imagegen_task_source.fetched_at IS '参考图导入/上传完成时间';
COMMENT ON COLUMN imagegen_task_source.created_at IS '创建时间';
COMMENT ON COLUMN imagegen_task_source.updated_at IS '更新时间';

CREATE INDEX idx_imagegen_task_source_tenant ON imagegen_task_source (tenant_id, updated_at DESC);
COMMENT ON INDEX idx_imagegen_task_source_tenant IS '按租户查询来源';
CREATE INDEX idx_imagegen_task_source_domain ON imagegen_task_source (tenant_id, source_domain);
COMMENT ON INDEX idx_imagegen_task_source_domain IS '按来源域名筛选';
