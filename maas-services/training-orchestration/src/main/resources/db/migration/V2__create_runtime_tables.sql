-- =============================================================
-- V2__create_runtime_tables.sql
-- 用途：创建运行时控制面表 runtime_node / task_dispatch（属本服务 maas_training）
-- =============================================================

CREATE TABLE runtime_node (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  node_id           VARCHAR(64)  NOT NULL,
  runtime_type      VARCHAR(16)  NOT NULL,
  host              VARCHAR(128),
  gpu_type          VARCHAR(32),
  gpu_count         INT,
  gpu_mem_mb        INT,
  status            VARCHAR(16)  NOT NULL DEFAULT 'online',
  last_heartbeat_at TIMESTAMPTZ,
  version           VARCHAR(32),
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version_lock      INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  runtime_node IS '运行时节点表；记录 WS 连接的运行时组件（puller/trainer/server）';
COMMENT ON COLUMN runtime_node.id                IS '主键，雪花 ID';
COMMENT ON COLUMN runtime_node.tenant_id         IS '租户 ID';
COMMENT ON COLUMN runtime_node.node_id           IS '节点唯一标识（WS 绑定）';
COMMENT ON COLUMN runtime_node.runtime_type      IS '运行时类型: puller/trainer/server/compressor';
COMMENT ON COLUMN runtime_node.host              IS '主机名/IP，可空';
COMMENT ON COLUMN runtime_node.gpu_type          IS 'GPU 型号，可空';
COMMENT ON COLUMN runtime_node.gpu_count         IS 'GPU 卡数，可空';
COMMENT ON COLUMN runtime_node.gpu_mem_mb        IS '单卡显存（MB），可空';
COMMENT ON COLUMN runtime_node.status            IS '状态: online/offline/busy，默认 online';
COMMENT ON COLUMN runtime_node.last_heartbeat_at IS '最近心跳时间，可空';
COMMENT ON COLUMN runtime_node.version           IS '组件版本，可空';
COMMENT ON COLUMN runtime_node.created_at        IS '创建时间，默认 now()';
COMMENT ON COLUMN runtime_node.updated_at        IS '更新时间';
COMMENT ON COLUMN runtime_node.created_by        IS '创建人 ID，可空';
COMMENT ON COLUMN runtime_node.updated_by        IS '更新人 ID，可空';
COMMENT ON COLUMN runtime_node.deleted           IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN runtime_node.version_lock      IS '乐观锁版本号（避免与组件 version 字段冲突）';

CREATE UNIQUE INDEX uq_runtime_node_node_id ON runtime_node (node_id);
COMMENT ON INDEX uq_runtime_node_node_id IS '节点唯一';
CREATE INDEX idx_runtime_node_type_status ON runtime_node (runtime_type, status);
COMMENT ON INDEX idx_runtime_node_type_status IS '按类型+状态选节点';
CREATE INDEX idx_runtime_node_heartbeat ON runtime_node (last_heartbeat_at);
COMMENT ON INDEX idx_runtime_node_heartbeat IS '离线检测';

CREATE TABLE task_dispatch (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL,
  task_id      VARCHAR(64)  NOT NULL,
  task_type    VARCHAR(16)  NOT NULL,
  biz_type     VARCHAR(32),
  biz_id       BIGINT,
  node_id      VARCHAR(64),
  status       VARCHAR(16)  NOT NULL DEFAULT 'assigned',
  progress     SMALLINT     NOT NULL DEFAULT 0,
  retry_count  INT          NOT NULL DEFAULT 0,
  assigned_at  TIMESTAMPTZ,
  acked_at     TIMESTAMPTZ,
  started_at   TIMESTAMPTZ,
  finished_at  TIMESTAMPTZ,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by   BIGINT,
  updated_by   BIGINT,
  deleted      SMALLINT     NOT NULL DEFAULT 0,
  version_lock INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  task_dispatch IS '任务下发记录表；WS 任务与执行节点的映射，供超时/重试/对账';
COMMENT ON COLUMN task_dispatch.id          IS '主键，雪花 ID';
COMMENT ON COLUMN task_dispatch.tenant_id   IS '租户 ID';
COMMENT ON COLUMN task_dispatch.task_id     IS 'WS 任务 ID（全局唯一，等价 engine_job_id）';
COMMENT ON COLUMN task_dispatch.task_type   IS '任务类型: pull/compress/train/infer';
COMMENT ON COLUMN task_dispatch.biz_type    IS '业务类型（多态逻辑引用），可空';
COMMENT ON COLUMN task_dispatch.biz_id      IS '业务 ID（多态逻辑引用），可空';
COMMENT ON COLUMN task_dispatch.node_id     IS '执行节点 node_id，可空';
COMMENT ON COLUMN task_dispatch.status      IS '状态: assigned/acked/running/succeeded/failed/cancelled/timeout，默认 assigned';
COMMENT ON COLUMN task_dispatch.progress    IS '进度 0-100，默认 0';
COMMENT ON COLUMN task_dispatch.retry_count IS '重试次数，默认 0';
COMMENT ON COLUMN task_dispatch.assigned_at IS '下发时间';
COMMENT ON COLUMN task_dispatch.acked_at    IS '受理时间';
COMMENT ON COLUMN task_dispatch.started_at  IS '开始执行时间';
COMMENT ON COLUMN task_dispatch.finished_at IS '结束时间';
COMMENT ON COLUMN task_dispatch.created_at  IS '创建时间，默认 now()';
COMMENT ON COLUMN task_dispatch.updated_at  IS '更新时间';
COMMENT ON COLUMN task_dispatch.created_by  IS '创建人 ID，可空';
COMMENT ON COLUMN task_dispatch.updated_by  IS '更新人 ID，可空';
COMMENT ON COLUMN task_dispatch.deleted     IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN task_dispatch.version_lock IS '乐观锁版本号';

CREATE UNIQUE INDEX uq_task_dispatch_task_id ON task_dispatch (task_id);
COMMENT ON INDEX uq_task_dispatch_task_id IS '任务唯一';
CREATE INDEX idx_task_dispatch_status ON task_dispatch (tenant_id, status);
COMMENT ON INDEX idx_task_dispatch_status IS '按状态查询在途任务';
CREATE INDEX idx_task_dispatch_biz ON task_dispatch (biz_type, biz_id);
COMMENT ON INDEX idx_task_dispatch_biz IS '按业务对象反查';
CREATE INDEX idx_task_dispatch_node ON task_dispatch (node_id);
COMMENT ON INDEX idx_task_dispatch_node IS '按节点反查';
