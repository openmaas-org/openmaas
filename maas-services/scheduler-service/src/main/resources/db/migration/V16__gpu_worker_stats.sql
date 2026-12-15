-- GPU worker 可观测性快照：缓存命中/淘汰、空闲与 guard 卸载累计计数
CREATE TABLE gpu_worker_stats (
  node_id             VARCHAR(64) PRIMARY KEY,
  tenant_id           BIGINT      NOT NULL DEFAULT 0,
  worker_id           VARCHAR(128),
  resident_endpoints  INT         NOT NULL DEFAULT 0,
  cache_hits          BIGINT      NOT NULL DEFAULT 0,
  cache_misses        BIGINT      NOT NULL DEFAULT 0,
  cache_evictions     BIGINT      NOT NULL DEFAULT 0,
  idle_unloads        BIGINT      NOT NULL DEFAULT 0,
  guard_unloads       BIGINT      NOT NULL DEFAULT 0,
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE gpu_worker_stats IS 'GPU worker 运行时可观测性快照（累计计数，重启归零）';
COMMENT ON COLUMN gpu_worker_stats.node_id IS 'worker/GPU 节点 ID';
COMMENT ON COLUMN gpu_worker_stats.tenant_id IS '租户 ID';
COMMENT ON COLUMN gpu_worker_stats.worker_id IS 'worker 标识';
COMMENT ON COLUMN gpu_worker_stats.resident_endpoints IS '当前驻留 endpoint 数';
COMMENT ON COLUMN gpu_worker_stats.cache_hits IS '共享模型缓存命中累计';
COMMENT ON COLUMN gpu_worker_stats.cache_misses IS '共享模型缓存未命中累计';
COMMENT ON COLUMN gpu_worker_stats.cache_evictions IS '共享模型缓存淘汰累计';
COMMENT ON COLUMN gpu_worker_stats.idle_unloads IS '空闲卸载累计';
COMMENT ON COLUMN gpu_worker_stats.guard_unloads IS 'guard 卸载累计';
COMMENT ON COLUMN gpu_worker_stats.updated_at IS '最近上报时间';

CREATE INDEX idx_gpu_worker_stats_updated ON gpu_worker_stats (updated_at DESC);
COMMENT ON INDEX idx_gpu_worker_stats_updated IS '按最近上报时间排序';
