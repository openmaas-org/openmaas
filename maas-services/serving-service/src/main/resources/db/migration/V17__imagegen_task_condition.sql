-- P1：Qwen 单图 subject 生成参考图（条件图）
CREATE TABLE imagegen_task_condition (
  id                  BIGINT       PRIMARY KEY,
  tenant_id           BIGINT       NOT NULL,
  task_id             BIGINT       NOT NULL,
  role                VARCHAR(16)  NOT NULL DEFAULT 'subject',
  bucket              VARCHAR(128) NOT NULL,
  object_key          VARCHAR(512) NOT NULL,
  content_type        VARCHAR(64)  NOT NULL,
  checksum            VARCHAR(80),
  size_bytes          BIGINT,
  width               INT,
  height              INT,
  status              VARCHAR(16)  NOT NULL DEFAULT 'ready',
  error_message       VARCHAR(512),
  preprocess_version  VARCHAR(32),
  created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  imagegen_task_condition IS '图像生成条件参考图；P1 仅支持每任务一张 subject';
COMMENT ON COLUMN imagegen_task_condition.id IS '主键，雪花 ID';
COMMENT ON COLUMN imagegen_task_condition.tenant_id IS '租户 ID';
COMMENT ON COLUMN imagegen_task_condition.task_id IS '关联 imagegen_task；P1 唯一';
COMMENT ON COLUMN imagegen_task_condition.role IS '条件角色；P1 固定 subject';
COMMENT ON COLUMN imagegen_task_condition.bucket IS '条件图 MinIO 桶';
COMMENT ON COLUMN imagegen_task_condition.object_key IS '条件图 MinIO 对象 key';
COMMENT ON COLUMN imagegen_task_condition.content_type IS '条件图 MIME：image/jpeg,image/png,image/webp';
COMMENT ON COLUMN imagegen_task_condition.checksum IS '条件图 sha256';
COMMENT ON COLUMN imagegen_task_condition.size_bytes IS '条件图字节数';
COMMENT ON COLUMN imagegen_task_condition.width IS '条件图宽度';
COMMENT ON COLUMN imagegen_task_condition.height IS '条件图高度';
COMMENT ON COLUMN imagegen_task_condition.status IS '状态：ready/failed';
COMMENT ON COLUMN imagegen_task_condition.error_message IS '失败原因';
COMMENT ON COLUMN imagegen_task_condition.preprocess_version IS '预处理版本；P1 为 native_v1';
COMMENT ON COLUMN imagegen_task_condition.created_at IS '创建时间';
COMMENT ON COLUMN imagegen_task_condition.updated_at IS '更新时间';

CREATE UNIQUE INDEX uk_imagegen_task_condition_task ON imagegen_task_condition (task_id);
CREATE INDEX idx_imagegen_task_condition_tenant ON imagegen_task_condition (tenant_id, created_at DESC);
