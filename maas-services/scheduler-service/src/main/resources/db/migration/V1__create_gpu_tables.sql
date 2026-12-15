-- =============================================================
-- V1__create_gpu_tables.sql
-- 用途：GPU 资源管理（M1 只读可见性）——物理卡 / 分配记录 / 调度事件
-- 约束：单库 maas，schema=gpu；跨服务引用（task_id/endpoint_id）为逻辑引用，不建 FK
-- =============================================================

-- ---------- 物理 GPU 卡（gpu-agent 上报） ----------
CREATE TABLE gpu_device (
  id                BIGINT       PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL DEFAULT 0,
  node_id           VARCHAR(64)  NOT NULL,
  device_index      INT          NOT NULL,
  vendor            VARCHAR(16)  NOT NULL,
  arch              VARCHAR(32),
  vram_total_bytes  BIGINT       NOT NULL,
  vram_used_bytes   BIGINT       NOT NULL DEFAULT 0,
  vram_free_bytes   BIGINT       NOT NULL DEFAULT 0,
  util_percent      INT,
  temp_c            INT,
  power_w           INT,
  rocm_version      VARCHAR(64),
  driver_version    VARCHAR(64),
  state             VARCHAR(16)  NOT NULL DEFAULT 'active',
  last_seen_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version           INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  gpu_device                   IS '物理 GPU 卡表；由 gpu-agent 采集上报（M1 只读可见）';
COMMENT ON COLUMN gpu_device.id                IS '主键，雪花 ID';
COMMENT ON COLUMN gpu_device.tenant_id         IS '租户 ID，物理资源默认 0（全局）';
COMMENT ON COLUMN gpu_device.node_id           IS '节点标识（hostname/nodeId）';
COMMENT ON COLUMN gpu_device.device_index      IS '节点内逻辑卡序号（HIP_VISIBLE_DEVICES 序号）';
COMMENT ON COLUMN gpu_device.vendor            IS '厂商: amd/nvidia';
COMMENT ON COLUMN gpu_device.arch              IS '架构: gfx1151 / sm_90 等';
COMMENT ON COLUMN gpu_device.vram_total_bytes  IS '显存总量（统一内存为可分配上限）';
COMMENT ON COLUMN gpu_device.vram_used_bytes   IS '已用显存（驱动口径）';
COMMENT ON COLUMN gpu_device.vram_free_bytes   IS '可用显存';
COMMENT ON COLUMN gpu_device.util_percent      IS 'GPU 利用率，可空';
COMMENT ON COLUMN gpu_device.temp_c            IS '温度（摄氏度），可空';
COMMENT ON COLUMN gpu_device.power_w           IS '功率（瓦），可空';
COMMENT ON COLUMN gpu_device.rocm_version      IS 'ROCm 版本，可空';
COMMENT ON COLUMN gpu_device.driver_version    IS '驱动版本，可空';
COMMENT ON COLUMN gpu_device.state             IS '状态: active/idle/unloaded/offline，默认 active';
COMMENT ON COLUMN gpu_device.last_seen_at      IS '最近心跳时间';
COMMENT ON COLUMN gpu_device.created_at        IS '创建时间，默认 now()';
COMMENT ON COLUMN gpu_device.updated_at        IS '更新时间';
COMMENT ON COLUMN gpu_device.version           IS '乐观锁版本号，默认 0';

CREATE UNIQUE INDEX uk_gpu_device ON gpu_device (node_id, device_index);
COMMENT ON INDEX uk_gpu_device IS '节点内卡序号唯一';
CREATE INDEX idx_gpu_device_state ON gpu_device (tenant_id, state);
COMMENT ON INDEX idx_gpu_device_state IS '按状态筛选';

-- ---------- GPU 分配记录（运行时自上报，任务级视图） ----------
CREATE TABLE gpu_allocation (
  id                    BIGINT       PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL,
  runtime_type          VARCHAR(24)  NOT NULL,
  task_id               VARCHAR(64)  NOT NULL,
  node_id               VARCHAR(64)  NOT NULL,
  device_indexes        INT[],
  container_name        VARCHAR(128),
  vram_requested_bytes  BIGINT,
  vram_used_bytes       BIGINT       NOT NULL DEFAULT 0,
  priority              VARCHAR(8)   NOT NULL DEFAULT 'DEFAULT',
  status                VARCHAR(16)  NOT NULL DEFAULT 'running',
  idle_since            TIMESTAMPTZ,
  last_active_at        TIMESTAMPTZ,
  checkpoint_uri        VARCHAR(256),
  reason                VARCHAR(128),
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  released_at           TIMESTAMPTZ,
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version               INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  gpu_allocation                       IS 'GPU 分配记录表；任务级视图（训练 jobId / 推理 endpointId）';
COMMENT ON COLUMN gpu_allocation.id                    IS '主键，雪花 ID';
COMMENT ON COLUMN gpu_allocation.tenant_id             IS '租户 ID';
COMMENT ON COLUMN gpu_allocation.runtime_type          IS '运行时类型: model-trainer/model-server/inference-worker 等';
COMMENT ON COLUMN gpu_allocation.task_id               IS '逻辑引用任务 ID（训练 jobId / 推理 endpointId）';
COMMENT ON COLUMN gpu_allocation.node_id               IS '所在节点';
COMMENT ON COLUMN gpu_allocation.device_indexes        IS '所在 GPU 逻辑序号数组';
COMMENT ON COLUMN gpu_allocation.container_name        IS '容器名，可空';
COMMENT ON COLUMN gpu_allocation.vram_requested_bytes  IS '显存限额（字节），M1 可空';
COMMENT ON COLUMN gpu_allocation.vram_used_bytes       IS '实际显存占用（字节）';
COMMENT ON COLUMN gpu_allocation.priority              IS '优先级: P0/P1/P2/DEFAULT，默认 DEFAULT';
COMMENT ON COLUMN gpu_allocation.status                IS '状态: running/released/offline，默认 running';
COMMENT ON COLUMN gpu_allocation.idle_since            IS '空闲起始时间，可空';
COMMENT ON COLUMN gpu_allocation.last_active_at        IS '最近活跃时间（请求/计算），可空';
COMMENT ON COLUMN gpu_allocation.checkpoint_uri        IS '检查点地址（抢占/迁移续跑预留），可空';
COMMENT ON COLUMN gpu_allocation.reason                IS '状态变更原因，可空';
COMMENT ON COLUMN gpu_allocation.created_at            IS '创建时间，默认 now()';
COMMENT ON COLUMN gpu_allocation.released_at           IS '释放时间，可空';
COMMENT ON COLUMN gpu_allocation.updated_at            IS '更新时间';
COMMENT ON COLUMN gpu_allocation.version               IS '乐观锁版本号，默认 0';

CREATE UNIQUE INDEX uk_gpu_allocation ON gpu_allocation (tenant_id, runtime_type, task_id);
COMMENT ON INDEX uk_gpu_allocation IS '同一任务同一时刻仅一条活跃分配';
CREATE INDEX idx_gpu_allocation_status ON gpu_allocation (tenant_id, status);
COMMENT ON INDEX idx_gpu_allocation_status IS '按状态筛选';
CREATE INDEX idx_gpu_allocation_node ON gpu_allocation (node_id);
COMMENT ON INDEX idx_gpu_allocation_node IS '按节点查询';

-- ---------- 调度事件（时间线） ----------
CREATE TABLE gpu_event (
  id             BIGINT       PRIMARY KEY,
  tenant_id      BIGINT       NOT NULL DEFAULT 0,
  type           VARCHAR(24)  NOT NULL,
  allocation_id  BIGINT,
  node_id        VARCHAR(64),
  device_index   INT,
  actor          VARCHAR(16)  NOT NULL DEFAULT 'system',
  reason         VARCHAR(128),
  detail_json    JSONB,
  created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  gpu_event               IS 'GPU 调度事件表（分配/释放/抢占/迁移/超时卸载等时间线）';
COMMENT ON COLUMN gpu_event.id            IS '主键，雪花 ID';
COMMENT ON COLUMN gpu_event.tenant_id     IS '租户 ID，默认 0';
COMMENT ON COLUMN gpu_event.type          IS '事件类型: alloc/release/preempt/migrate/timeout_unload/wakeup/oom/offline';
COMMENT ON COLUMN gpu_event.allocation_id IS '逻辑引用 gpu_allocation.id，可空';
COMMENT ON COLUMN gpu_event.node_id       IS '节点，可空';
COMMENT ON COLUMN gpu_event.device_index  IS '卡序号，可空';
COMMENT ON COLUMN gpu_event.actor         IS '操作者: system/auto/manual，默认 system';
COMMENT ON COLUMN gpu_event.reason        IS '触发原因，可空';
COMMENT ON COLUMN gpu_event.detail_json   IS '事件详情 JSONB，可空';
COMMENT ON COLUMN gpu_event.created_at    IS '发生时间，默认 now()';

CREATE INDEX idx_gpu_event_time ON gpu_event (tenant_id, created_at DESC);
COMMENT ON INDEX idx_gpu_event_time IS '按时间倒序查询';
CREATE INDEX idx_gpu_event_type ON gpu_event (tenant_id, type);
COMMENT ON INDEX idx_gpu_event_type IS '按事件类型筛选';
