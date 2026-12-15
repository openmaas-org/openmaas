-- =============================================================
-- V1__create_node_tables.sql
-- 用途：节点代理与运行时组件编排（M3）——节点注册/组件实例/指令审计
-- 约束：单库 maas，schema=node；node_id/component_id 为业务唯一键（雪花 ID 存 id）
-- =============================================================

-- ---------------- 节点 ----------------
CREATE TABLE node (
  id                BIGINT       PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL DEFAULT 0,
  node_id           VARCHAR(32)  NOT NULL,
  hostname          VARCHAR(128) NOT NULL,
  ip_address        VARCHAR(64),
  status            VARCHAR(16)  NOT NULL DEFAULT 'offline',
  agent_version     VARCHAR(32),
  vendor            VARCHAR(16),
  env_json          JSONB,
  component_count   INT          NOT NULL DEFAULT 0,
  gpu_count         INT          NOT NULL DEFAULT 0,
  disabled          BOOLEAN      NOT NULL DEFAULT false,
  token_hash        VARCHAR(128),
  last_heartbeat_at TIMESTAMPTZ,
  registered_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  node                   IS '计算节点（由 maas-node-agent 注册）';
COMMENT ON COLUMN node.id                IS '主键，雪花 ID';
COMMENT ON COLUMN node.tenant_id         IS '租户 ID（基础设施节点默认 0）';
COMMENT ON COLUMN node.node_id           IS '节点业务标识：hash(machine-id+GPU UUID)，可用 MAAS_NODE_ID 覆盖';
COMMENT ON COLUMN node.hostname          IS '主机名';
COMMENT ON COLUMN node.ip_address        IS '上报 IP';
COMMENT ON COLUMN node.status            IS '状态：online/offline/disabled';
COMMENT ON COLUMN node.agent_version     IS 'node-agent 版本';
COMMENT ON COLUMN node.vendor            IS 'GPU 厂商：nvidia/amd/ascend';
COMMENT ON COLUMN node.env_json          IS '环境快照 JSON（GPU/驱动/ROCm/CUDA/Python/磁盘/内存）';
COMMENT ON COLUMN node.component_count   IS '组件实例数（冗余计数）';
COMMENT ON COLUMN node.gpu_count         IS 'GPU 卡数';
COMMENT ON COLUMN node.disabled          IS '是否禁用（禁用后拒绝其 agent 连接）';
COMMENT ON COLUMN node.token_hash        IS '节点 token 散列（bootstrap 注册后签发）';
COMMENT ON COLUMN node.last_heartbeat_at IS '最后心跳时间';
COMMENT ON COLUMN node.registered_at     IS '首次注册时间';
COMMENT ON COLUMN node.deleted           IS '逻辑删除：0 正常 / 1 已删除';
CREATE UNIQUE INDEX uk_node_node_id ON node (node_id) WHERE deleted = 0;
CREATE INDEX idx_node_status ON node (status);
COMMENT ON INDEX uk_node_node_id IS '节点业务标识唯一';
COMMENT ON INDEX idx_node_status IS '按状态筛选';

-- ---------------- 组件实例 ----------------
CREATE TABLE node_component (
  id            BIGINT       PRIMARY KEY,
  tenant_id     BIGINT       NOT NULL DEFAULT 0,
  component_id  VARCHAR(32)  NOT NULL,
  node_id       VARCHAR(32)  NOT NULL,
  role          VARCHAR(32)  NOT NULL,
  name          VARCHAR(64)  NOT NULL,
  status        VARCHAR(16)  NOT NULL DEFAULT 'pending',
  image         VARCHAR(255),
  tag           VARCHAR(64),
  replicas      INT          NOT NULL DEFAULT 1,
  ports_json    JSONB,
  resources_json JSONB,
  env_json      JSONB,
  container_id  VARCHAR(128),
  log_level     VARCHAR(16),
  error_message VARCHAR(512),
  deployed_at   TIMESTAMPTZ,
  created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted       SMALLINT     NOT NULL DEFAULT 0,
  version       INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  node_component              IS '节点上的运行时组件实例';
COMMENT ON COLUMN node_component.id           IS '主键，雪花 ID';
COMMENT ON COLUMN node_component.component_id IS '组件业务标识（服务端生成，雪花 ID 字符串）';
COMMENT ON COLUMN node_component.node_id      IS '所属节点业务标识';
COMMENT ON COLUMN node_component.role         IS '组件类型：model-server/model-trainer/model-compressor/dataset-importer/model-puller';
COMMENT ON COLUMN node_component.name         IS '实例名：infer-worker-1/train-worker-1/...';
COMMENT ON COLUMN node_component.status       IS '状态：pending/deploying/running/stopping/stopped/failed/upgrading/uninstalling';
COMMENT ON COLUMN node_component.image        IS '镜像名（不含 tag）';
COMMENT ON COLUMN node_component.tag          IS '镜像标签';
COMMENT ON COLUMN node_component.replicas     IS '副本数';
COMMENT ON COLUMN node_component.ports_json   IS '端口列表 JSON';
COMMENT ON COLUMN node_component.resources_json IS '资源限制 JSON（cpu/memory/gpuCount）';
COMMENT ON COLUMN node_component.env_json     IS '容器环境变量 JSON';
COMMENT ON COLUMN node_component.container_id IS 'Docker 容器 ID';
COMMENT ON COLUMN node_component.log_level    IS '日志级别（动态调整）';
COMMENT ON COLUMN node_component.error_message IS '最近失败原因';
COMMENT ON COLUMN node_component.deployed_at  IS '上次部署时间';
COMMENT ON COLUMN node_component.deleted      IS '逻辑删除：0 正常 / 1 已删除';
CREATE UNIQUE INDEX uk_node_component_id ON node_component (component_id) WHERE deleted = 0;
CREATE INDEX idx_node_component_node ON node_component (node_id, status);
COMMENT ON INDEX uk_node_component_id IS '组件业务标识唯一';
COMMENT ON INDEX idx_node_component_node IS '按节点与状态筛选';

-- ---------------- 指令审计 ----------------
CREATE TABLE node_command (
  id            BIGINT       PRIMARY KEY,
  tenant_id     BIGINT       NOT NULL DEFAULT 0,
  command_id    VARCHAR(32)  NOT NULL,
  node_id       VARCHAR(32)  NOT NULL,
  component_id  VARCHAR(32),
  command       VARCHAR(32)  NOT NULL,
  status        VARCHAR(16)  NOT NULL DEFAULT 'pending',
  payload_json  JSONB,
  result_json   JSONB,
  requested_by  VARCHAR(64),
  created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  node_command              IS '节点指令审计（下发与结果）';
COMMENT ON COLUMN node_command.id           IS '主键，雪花 ID';
COMMENT ON COLUMN node_command.command_id   IS '指令业务标识（服务端生成）';
COMMENT ON COLUMN node_command.node_id      IS '目标节点业务标识';
COMMENT ON COLUMN node_command.component_id IS '目标组件业务标识（可空）';
COMMENT ON COLUMN node_command.command      IS '指令：deploy/start/stop/restart/upgrade/uninstall/log_tail/log_search/set_log_level';
COMMENT ON COLUMN node_command.status       IS '状态：pending/sent/acked/succeeded/failed/timeout';
COMMENT ON COLUMN node_command.payload_json IS '指令负载 JSON';
COMMENT ON COLUMN node_command.result_json  IS '结果负载 JSON';
COMMENT ON COLUMN node_command.requested_by IS '发起人（用户名）';
CREATE UNIQUE INDEX uk_node_command_id ON node_command (command_id);
CREATE INDEX idx_node_command_node ON node_command (node_id, created_at);
COMMENT ON INDEX uk_node_command_id IS '指令业务标识唯一';
COMMENT ON INDEX idx_node_command_node IS '按节点按时间检索指令';
