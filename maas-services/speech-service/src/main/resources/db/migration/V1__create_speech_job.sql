-- =============================================================
-- V1__create_speech_job.sql
-- 用途：语音应用异步任务（ASR/TTS）；PostgreSQL 为唯一状态事实源
-- 关联：docs/plan/runtime/speech-client-phase1-design.md
-- =============================================================

CREATE TABLE speech_job (
  id                    BIGINT PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL,
  user_id               BIGINT       NOT NULL,
  service_id            VARCHAR(128) NOT NULL,
  revision_id           VARCHAR(128) NOT NULL,
  mode                  VARCHAR(8)   NOT NULL,
  status                VARCHAR(16)  NOT NULL DEFAULT 'queued',
  engine_id             VARCHAR(64)  NOT NULL,
  engine_version        VARCHAR(64)  NOT NULL,
  model_revision         VARCHAR(128) NOT NULL,
  voice_id              VARCHAR(64),
  speed                 NUMERIC(4,2),
  language              VARCHAR(16)  NOT NULL DEFAULT 'zh-CN',
  input_bucket          VARCHAR(128),
  input_object_key      VARCHAR(512),
  input_format          VARCHAR(16),
  input_bytes           BIGINT,
  input_duration_ms     BIGINT,
  text_sha256           VARCHAR(64),
  text_chars            INTEGER,
  transcript            TEXT,
  output_bucket         VARCHAR(128),
  output_object_key     VARCHAR(512),
  output_format         VARCHAR(16),
  output_bytes          BIGINT,
  output_duration_ms    BIGINT,
  output_sha256         VARCHAR(64),
  artifact_id           BIGINT,
  error_code            VARCHAR(64),
  error_message         VARCHAR(512),
  idempotency_key       VARCHAR(128),
  request_id            VARCHAR(64),
  trace_id              VARCHAR(64),
  worker_id             VARCHAR(128),
  worker_job_id         VARCHAR(128),
  lease_until           TIMESTAMPTZ,
  attempts              INTEGER      NOT NULL DEFAULT 0,
  expires_at            TIMESTAMPTZ,
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  started_at            TIMESTAMPTZ,
  finished_at           TIMESTAMPTZ,
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version               INTEGER      NOT NULL DEFAULT 0,
  CONSTRAINT ck_speech_job_mode CHECK (mode IN ('asr', 'tts')),
  CONSTRAINT ck_speech_job_status CHECK (status IN (
    'queued', 'running', 'succeeded', 'failed', 'cancelled', 'expired')),
  CONSTRAINT ck_speech_job_attempts CHECK (attempts >= 0),
  CONSTRAINT ck_speech_job_speed CHECK (speed IS NULL OR (speed >= 0.5 AND speed <= 2.0))
);

COMMENT ON TABLE speech_job IS '语音应用异步任务；PostgreSQL 为唯一状态事实源，租约调度';
COMMENT ON COLUMN speech_job.id                    IS '主键，雪花 ID';
COMMENT ON COLUMN speech_job.tenant_id             IS '租户 ID，行级隔离/RLS 兜底';
COMMENT ON COLUMN speech_job.user_id               IS '调用用户 ID';
COMMENT ON COLUMN speech_job.service_id            IS '公开服务标识，如 speech:asr-zh/speech:tts-zh';
COMMENT ON COLUMN speech_job.revision_id           IS '服务/引擎修订标识，用于审计与回溯';
COMMENT ON COLUMN speech_job.mode                  IS '任务模式：asr/tts';
COMMENT ON COLUMN speech_job.status                IS '状态：queued/running/succeeded/failed/cancelled/expired';
COMMENT ON COLUMN speech_job.engine_id             IS '内部引擎标识，不返回客户端';
COMMENT ON COLUMN speech_job.engine_version        IS '引擎/运行时版本';
COMMENT ON COLUMN speech_job.model_revision        IS '权重 revision/commit/sha256';
COMMENT ON COLUMN speech_job.voice_id              IS 'TTS 音色 ID；ASR 为空';
COMMENT ON COLUMN speech_job.speed                 IS 'TTS 语速；ASR 为空';
COMMENT ON COLUMN speech_job.language              IS '语言，默认 zh-CN';
COMMENT ON COLUMN speech_job.input_bucket          IS 'ASR 临时输入桶，默认 maas-app-staging';
COMMENT ON COLUMN speech_job.input_object_key      IS 'ASR 临时输入对象 key；终态删除';
COMMENT ON COLUMN speech_job.input_format          IS '输入音频格式：wav/mp3/m4a/flac/ogg';
COMMENT ON COLUMN speech_job.input_bytes           IS '输入音频字节数';
COMMENT ON COLUMN speech_job.input_duration_ms     IS '输入音频时长（毫秒）';
COMMENT ON COLUMN speech_job.text_sha256           IS 'TTS 文本 sha256；不存原文';
COMMENT ON COLUMN speech_job.text_chars            IS 'TTS 文本字符数';
COMMENT ON COLUMN speech_job.transcript            IS 'ASR 转写结果；24h 后清空';
COMMENT ON COLUMN speech_job.output_bucket         IS 'TTS 输出桶，默认 maas-app-outputs';
COMMENT ON COLUMN speech_job.output_object_key     IS 'TTS 输出对象 key';
COMMENT ON COLUMN speech_job.output_format         IS '输出音频格式，Phase 1 固定 wav';
COMMENT ON COLUMN speech_job.output_bytes          IS '输出音频字节数';
COMMENT ON COLUMN speech_job.output_duration_ms    IS '输出音频时长（毫秒）';
COMMENT ON COLUMN speech_job.output_sha256         IS '输出音频 sha256';
COMMENT ON COLUMN speech_job.artifact_id           IS '对外产物 ID；ASR 可空';
COMMENT ON COLUMN speech_job.error_code            IS '标准语义错误码';
COMMENT ON COLUMN speech_job.error_message         IS '安全错误摘要，不含堆栈/路径/凭据';
COMMENT ON COLUMN speech_job.idempotency_key       IS '提交幂等键；同租户同用户唯一';
COMMENT ON COLUMN speech_job.request_id            IS '客户端请求 ID，用于链路关联';
COMMENT ON COLUMN speech_job.trace_id              IS '链路追踪 ID';
COMMENT ON COLUMN speech_job.worker_id             IS '持租约的 worker 标识';
COMMENT ON COLUMN speech_job.worker_job_id         IS 'worker 内部任务 ID';
COMMENT ON COLUMN speech_job.lease_until           IS '任务租约到期时间；过期由 reaper 处理';
COMMENT ON COLUMN speech_job.attempts              IS '已尝试次数';
COMMENT ON COLUMN speech_job.expires_at            IS '结果/产物过期时间；DB 为 API 判断依据';
COMMENT ON COLUMN speech_job.created_at            IS '创建时间；对象日期分片使用其 UTC 日期';
COMMENT ON COLUMN speech_job.started_at            IS '开始执行时间';
COMMENT ON COLUMN speech_job.finished_at           IS '终态时间';
COMMENT ON COLUMN speech_job.updated_at            IS '更新时间';
COMMENT ON COLUMN speech_job.version               IS '乐观锁版本号';

CREATE UNIQUE INDEX uq_speech_job_idempotency
  ON speech_job (tenant_id, user_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;
COMMENT ON INDEX uq_speech_job_idempotency IS '同租户同用户幂等键唯一，避免重复扣配额/产物';

CREATE INDEX idx_speech_job_queue
  ON speech_job (status, created_at);
COMMENT ON INDEX idx_speech_job_queue IS '调度扫描：按状态和创建时间';

CREATE INDEX idx_speech_job_lease
  ON speech_job (status, lease_until);
COMMENT ON INDEX idx_speech_job_lease IS '租约过期回收';

CREATE INDEX idx_speech_job_tenant_user
  ON speech_job (tenant_id, user_id, created_at DESC);
COMMENT ON INDEX idx_speech_job_tenant_user IS '按租户/用户查询任务与审计';

CREATE INDEX idx_speech_job_expiry
  ON speech_job (expires_at)
  WHERE status IN ('succeeded', 'failed', 'cancelled');
COMMENT ON INDEX idx_speech_job_expiry IS '结果/产物过期清理';
