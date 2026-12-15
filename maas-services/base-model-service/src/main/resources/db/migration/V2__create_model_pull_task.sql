-- =============================================================
-- V2__create_model_pull_task.sql
-- 用途：创建基模拉取任务表 model_pull_task
-- =============================================================

CREATE TABLE model_pull_task (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  base_model_id     BIGINT       NOT NULL,
  source            VARCHAR(16)  NOT NULL,
  repo_id           VARCHAR(256) NOT NULL,
  revision          VARCHAR(64),
  mirror_endpoint   VARCHAR(256),
  status            VARCHAR(16)  NOT NULL DEFAULT 'pending',
  progress          SMALLINT     NOT NULL DEFAULT 0,
  total_bytes       BIGINT,
  downloaded_bytes  BIGINT       NOT NULL DEFAULT 0,
  total_files       INT,
  completed_files   INT          NOT NULL DEFAULT 0,
  output_uri        VARCHAR(512),
  files_json        JSONB,
  error_message     TEXT,
  started_at        TIMESTAMPTZ,
  finished_at       TIMESTAMPTZ,
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  model_pull_task IS '基模拉取任务表；一次拉取一条记录，记录进度与结果，是进度查询的事实来源';
COMMENT ON COLUMN model_pull_task.id               IS '主键，雪花 ID，返回给前端的 task_id';
COMMENT ON COLUMN model_pull_task.tenant_id        IS '租户 ID，所有查询强制过滤';
COMMENT ON COLUMN model_pull_task.base_model_id    IS '逻辑引用 base_model.id（同库可建物理 FK，M0 不建）';
COMMENT ON COLUMN model_pull_task.source           IS '来源: hf/modelscope';
COMMENT ON COLUMN model_pull_task.repo_id          IS '模型仓库 ID，如 Qwen/Qwen2.5-7B-Instruct';
COMMENT ON COLUMN model_pull_task.revision         IS '版本/commit，如 main；为空按默认分支';
COMMENT ON COLUMN model_pull_task.mirror_endpoint  IS '本次拉取使用的 HF 镜像地址快照；为空用官方源';
COMMENT ON COLUMN model_pull_task.status           IS '状态: pending/running/succeeded/failed/cancelled，默认 pending';
COMMENT ON COLUMN model_pull_task.progress         IS '下载进度百分比 0-100，由 WS TASK_PROGRESS 上报后落库';
COMMENT ON COLUMN model_pull_task.total_bytes      IS '待下载总字节数，解析文件清单后回填，可空';
COMMENT ON COLUMN model_pull_task.downloaded_bytes IS '已下载字节数，由 WS 上报累加，默认 0';
COMMENT ON COLUMN model_pull_task.total_files      IS '待下载文件总数，可空';
COMMENT ON COLUMN model_pull_task.completed_files  IS '已完成文件数，默认 0';
COMMENT ON COLUMN model_pull_task.output_uri       IS '拉取产物在 MinIO 的存储前缀，成功时回写';
COMMENT ON COLUMN model_pull_task.files_json       IS '文件过滤规则快照 JSONB，如 {"include":["*.safetensors"]}；为空表示全部文件';
COMMENT ON COLUMN model_pull_task.error_message    IS '失败原因，失败时写入';
COMMENT ON COLUMN model_pull_task.started_at       IS '任务开始时间（进入 running），可空';
COMMENT ON COLUMN model_pull_task.finished_at      IS '任务结束时间（成功/失败/取消），可空';
COMMENT ON COLUMN model_pull_task.created_at       IS '创建时间，默认 now()';
COMMENT ON COLUMN model_pull_task.updated_at       IS '更新时间';
COMMENT ON COLUMN model_pull_task.created_by       IS '创建人 ID，可空';
COMMENT ON COLUMN model_pull_task.updated_by       IS '更新人 ID，可空';
COMMENT ON COLUMN model_pull_task.deleted          IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN model_pull_task.version          IS '乐观锁版本号，默认 0';

CREATE INDEX idx_pull_task_status ON model_pull_task (tenant_id, status);
COMMENT ON INDEX idx_pull_task_status IS '按租户+状态查询进行中任务';
CREATE INDEX idx_pull_task_model  ON model_pull_task (base_model_id);
COMMENT ON INDEX idx_pull_task_model IS '按基模查询拉取历史';
-- 部分唯一索引：防止对同一基模并发发起多个未结束的拉取（M0 并发防重）
CREATE UNIQUE INDEX uq_pull_task_active ON model_pull_task (base_model_id)
  WHERE status IN ('pending', 'running');
COMMENT ON INDEX uq_pull_task_active IS '并发防重：同一基模同时仅允许一个 pending/running 拉取任务';
