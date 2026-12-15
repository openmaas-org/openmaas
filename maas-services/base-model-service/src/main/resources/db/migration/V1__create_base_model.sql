-- =============================================================
-- V1__create_base_model.sql
-- 用途：创建基模元信息表 base_model
-- 约束：跨服务仅存逻辑引用，不建跨服务物理 FK
-- =============================================================

CREATE TABLE base_model (
  id                    BIGINT PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL,
  name                  VARCHAR(128) NOT NULL,
  family                VARCHAR(32),
  provider              VARCHAR(64),
  parameter_scale       VARCHAR(16),
  parameter_count       BIGINT,
  license_type          VARCHAR(32),
  license_commercial_ok BOOLEAN      NOT NULL DEFAULT false,
  context_length        INT,
  tokenizer             VARCHAR(64),
  chat_template         TEXT,
  quant_format          VARCHAR(16),
  weight_format         VARCHAR(16),
  model_uri             VARCHAR(512),
  size_bytes            BIGINT,
  checksum              VARCHAR(64),
  source                VARCHAR(16)  NOT NULL DEFAULT 'hf',
  source_repo_id        VARCHAR(256),
  source_revision       VARCHAR(64),
  mirror_endpoint       VARCHAR(256) DEFAULT 'https://hf-mirror.com',
  tags                  JSONB        DEFAULT NULL,
  status                VARCHAR(16)  NOT NULL DEFAULT 'registered',
  description           TEXT,
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by            BIGINT,
  updated_by            BIGINT,
  deleted               SMALLINT     NOT NULL DEFAULT 0,
  version               INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  base_model IS '基模（开源大模型）元信息表；存储模型描述与 MinIO 落盘信息，不存权重文件本身';
COMMENT ON COLUMN base_model.id                    IS '主键，雪花 ID';
COMMENT ON COLUMN base_model.tenant_id             IS '租户 ID；私有化单租户默认 0；所有查询强制过滤';
COMMENT ON COLUMN base_model.name                  IS '基模显示名，如 Qwen2.5-7B-Instruct；与 weight_format 联合唯一';
COMMENT ON COLUMN base_model.family                IS '模型家族: Qwen/Llama/DeepSeek/GLM，可空';
COMMENT ON COLUMN base_model.provider              IS '提供方，如 Alibaba/Meta，可空';
COMMENT ON COLUMN base_model.parameter_scale       IS '参数档位: 0.5B/7B/14B/70B/500B+，可空';
COMMENT ON COLUMN base_model.parameter_count       IS '精确参数量（个），可空';
COMMENT ON COLUMN base_model.license_type          IS '许可证: apache/mit/llama/qwen/commercial/custom，可空';
COMMENT ON COLUMN base_model.license_commercial_ok IS '是否允许商用；商用白名单门禁依据，默认 false';
COMMENT ON COLUMN base_model.context_length        IS '上下文长度（tokens），可空';
COMMENT ON COLUMN base_model.tokenizer             IS 'tokenizer 标识，如 Qwen2Tokenizer，可空';
COMMENT ON COLUMN base_model.chat_template         IS '对话模板原文（Jinja），可空';
COMMENT ON COLUMN base_model.quant_format          IS '量化格式: none/fp16/bf16/gptq/awq/gguf，可空';
COMMENT ON COLUMN base_model.weight_format         IS '权重格式: safetensors/bin/gguf；与 name 联合唯一';
COMMENT ON COLUMN base_model.model_uri             IS '模型在 MinIO 的存储前缀，形如 s3://maas-models/base-models/tenant-0/{id}/{revision}/；拉取成功后回写';
COMMENT ON COLUMN base_model.size_bytes            IS '模型总体积（字节），拉取成功后按清单汇总回写';
COMMENT ON COLUMN base_model.checksum              IS '整体校验和（sha256），多文件模型取 _manifest.json 的 sha256';
COMMENT ON COLUMN base_model.source                IS '来源: builtin/uploaded/hf/import，默认 hf';
COMMENT ON COLUMN base_model.source_repo_id        IS 'HuggingFace 仓库 ID，如 Qwen/Qwen2.5-7B-Instruct，可空';
COMMENT ON COLUMN base_model.source_revision       IS 'HuggingFace 版本/commit，如 main 或 commit hash，可空';
COMMENT ON COLUMN base_model.mirror_endpoint       IS 'HF 镜像站地址；默认 https://hf-mirror.com；为空时使用官方 https://huggingface.co';
COMMENT ON COLUMN base_model.tags                  IS '标签数组（JSONB），如 ["chat","general"]，可空；M0 不建索引';
COMMENT ON COLUMN base_model.status                IS '状态: registered/available/offline/deprecated，默认 registered；拉取成功后置 available';
COMMENT ON COLUMN base_model.description           IS '描述，可空';
COMMENT ON COLUMN base_model.created_at            IS '创建时间，默认 now()';
COMMENT ON COLUMN base_model.updated_at            IS '更新时间，随更新刷新';
COMMENT ON COLUMN base_model.created_by            IS '创建人 ID，可空';
COMMENT ON COLUMN base_model.updated_by            IS '更新人 ID，可空';
COMMENT ON COLUMN base_model.deleted               IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN base_model.version               IS '乐观锁版本号，MyBatis-Plus @Version，默认 0';

CREATE UNIQUE INDEX uq_base_model_name_fmt ON base_model (tenant_id, name, weight_format) WHERE deleted = 0;
COMMENT ON INDEX uq_base_model_name_fmt IS '唯一约束：同租户下 名称+权重格式 唯一（排除软删）';

CREATE INDEX idx_base_model_family   ON base_model (tenant_id, family, parameter_scale);
COMMENT ON INDEX idx_base_model_family IS '按家族+档位筛选';
CREATE INDEX idx_base_model_status   ON base_model (tenant_id, status);
COMMENT ON INDEX idx_base_model_status IS '按状态筛选';
CREATE INDEX idx_base_model_license  ON base_model (tenant_id, license_commercial_ok);
COMMENT ON INDEX idx_base_model_license IS '按商用许可筛选';
CREATE INDEX idx_base_model_checksum ON base_model (checksum);
COMMENT ON INDEX idx_base_model_checksum IS '按校验和去重/查重';
