-- =============================================================
-- V1__create_inference_instance.sql
-- 用途：创建推理实例表 inference_instance
-- 约束：artifact_id / base_model_id 为跨服务逻辑引用，不建 FK
-- =============================================================

CREATE TABLE inference_instance (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  name              VARCHAR(128) NOT NULL,
  artifact_id       BIGINT       NOT NULL,
  base_model_id     BIGINT,
  engine            VARCHAR(16)  NOT NULL DEFAULT 'vllm',
  engine_version    VARCHAR(32),
  deployment_type   VARCHAR(16)  NOT NULL DEFAULT 'process',
  endpoint_url      VARCHAR(256),
  api_key           VARCHAR(256),
  openai_compatible BOOLEAN      NOT NULL DEFAULT true,
  replicas          INT          NOT NULL DEFAULT 1,
  gpu_type          VARCHAR(32),
  gpu_count         INT,
  node_name         VARCHAR(64),
  resource_spec_json JSONB,
  config_json       JSONB,
  health_status     VARCHAR(16)  NOT NULL DEFAULT 'unknown',
  last_health_at    TIMESTAMPTZ,
  metrics_json      JSONB,
  status            VARCHAR(16)  NOT NULL DEFAULT 'creating',
  error_message     TEXT,
  started_at        TIMESTAMPTZ,
  stopped_at        TIMESTAMPTZ,
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  inference_instance IS '推理实例表；一个实例对应一个 model-server 部署与 OpenAI 兼容 endpoint';
COMMENT ON COLUMN inference_instance.id                IS '主键，雪花 ID';
COMMENT ON COLUMN inference_instance.tenant_id         IS '租户 ID，所有查询强制过滤';
COMMENT ON COLUMN inference_instance.name              IS '实例名';
COMMENT ON COLUMN inference_instance.artifact_id       IS '逻辑引用 model_artifact.id（跨服务，无 FK）';
COMMENT ON COLUMN inference_instance.base_model_id     IS '冗余，逻辑引用 base_model.id';
COMMENT ON COLUMN inference_instance.engine            IS '引擎: vllm/tgi/ollama';
COMMENT ON COLUMN inference_instance.engine_version    IS '引擎版本，可空';
COMMENT ON COLUMN inference_instance.deployment_type   IS '部署方式: docker/k8s/process，默认 process';
COMMENT ON COLUMN inference_instance.endpoint_url      IS '推理服务地址（model-server 上报）';
COMMENT ON COLUMN inference_instance.api_key           IS '访问密钥（加密存储），可空';
COMMENT ON COLUMN inference_instance.openai_compatible IS '是否 OpenAI 兼容，默认 true';
COMMENT ON COLUMN inference_instance.replicas          IS '副本数，默认 1';
COMMENT ON COLUMN inference_instance.gpu_type          IS 'GPU 型号，可空';
COMMENT ON COLUMN inference_instance.gpu_count         IS 'GPU 卡数，可空';
COMMENT ON COLUMN inference_instance.node_name         IS '节点名，可空';
COMMENT ON COLUMN inference_instance.resource_spec_json IS '资源规格 JSONB，可空';
COMMENT ON COLUMN inference_instance.config_json       IS '推理参数 JSONB（max_model_len 等），可空';
COMMENT ON COLUMN inference_instance.health_status     IS '健康状态: healthy/unhealthy/unknown，默认 unknown';
COMMENT ON COLUMN inference_instance.last_health_at    IS '最近健康检查时间，可空';
COMMENT ON COLUMN inference_instance.metrics_json      IS '指标快照 JSONB（qps/latency），可空';
COMMENT ON COLUMN inference_instance.status            IS '状态: creating/deploying/running/upgrading/degraded/failed/stopped，默认 creating';
COMMENT ON COLUMN inference_instance.error_message     IS '失败原因，M0 新增字段，可空';
COMMENT ON COLUMN inference_instance.started_at        IS '启动时间，可空';
COMMENT ON COLUMN inference_instance.stopped_at        IS '停止时间，可空';
COMMENT ON COLUMN inference_instance.created_at        IS '创建时间，默认 now()';
COMMENT ON COLUMN inference_instance.updated_at        IS '更新时间';
COMMENT ON COLUMN inference_instance.created_by        IS '创建人 ID，可空';
COMMENT ON COLUMN inference_instance.updated_by        IS '更新人 ID，可空';
COMMENT ON COLUMN inference_instance.deleted           IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN inference_instance.version           IS '乐观锁版本号，默认 0';

-- M0 说明：多个实例可共享同一 model-server endpoint（单实例多模型），故 endpoint_url 建普通索引而非唯一索引
CREATE INDEX idx_inference_endpoint ON inference_instance (endpoint_url);
COMMENT ON INDEX idx_inference_endpoint IS '按 endpoint 查询（非唯一，允许多实例共享）';
CREATE INDEX idx_inference_status ON inference_instance (tenant_id, status);
COMMENT ON INDEX idx_inference_status IS '按状态筛选';
CREATE INDEX idx_inference_artifact ON inference_instance (artifact_id);
COMMENT ON INDEX idx_inference_artifact IS '按制品反查';
CREATE INDEX idx_inference_base_model ON inference_instance (base_model_id);
COMMENT ON INDEX idx_inference_base_model IS '按基模反查';
CREATE INDEX idx_inference_engine ON inference_instance (engine);
COMMENT ON INDEX idx_inference_engine IS '按引擎筛选';
