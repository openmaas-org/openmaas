-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V22：运行时任务上下文快照；用于 GPU 租约页展示任务、实际显存和耗时

CREATE TABLE gpu.gpu_task_context (
  tenant_id        BIGINT       NOT NULL,
  task_id          VARCHAR(160) NOT NULL,
  runtime_type     VARCHAR(64),
  worker_id        VARCHAR(128),
  kind             VARCHAR(32)  NOT NULL,
  title            VARCHAR(256) NOT NULL,
  subtitle         TEXT,
  phase            VARCHAR(32),
  progress         SMALLINT,
  actual_vram_mb   BIGINT,
  peak_vram_mb     BIGINT,
  started_at       TIMESTAMPTZ,
  finished_at      TIMESTAMPTZ,
  ref_url          VARCHAR(512),
  metadata_json    JSONB,
  source           VARCHAR(16)  NOT NULL DEFAULT 'runtime',
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, task_id)
);

CREATE INDEX idx_gpu_task_context_worker
  ON gpu.gpu_task_context (tenant_id, runtime_type, worker_id, updated_at DESC);
CREATE INDEX idx_gpu_task_context_updated
  ON gpu.gpu_task_context (tenant_id, updated_at DESC);

COMMENT ON TABLE gpu.gpu_task_context IS 'GPU 任务上下文快照；由运行时上报，scheduler 只读展示';
COMMENT ON COLUMN gpu.gpu_task_context.task_id IS '运行时任务 ID';
COMMENT ON COLUMN gpu.gpu_task_context.kind IS '任务类型：imagegen/compress/training/inference/translation';
COMMENT ON COLUMN gpu.gpu_task_context.actual_vram_mb IS '任务实际显存占用 MiB；未上报为空';
COMMENT ON COLUMN gpu.gpu_task_context.peak_vram_mb IS '任务峰值显存 MiB；未上报为空';
COMMENT ON COLUMN gpu.gpu_task_context.metadata_json IS '任务安全摘要字段';
