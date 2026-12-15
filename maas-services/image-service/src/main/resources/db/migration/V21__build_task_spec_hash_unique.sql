-- F6（ADR-0012）：同租户+spec_hash 活动任务唯一（仅约束非空 hash）
CREATE UNIQUE INDEX IF NOT EXISTS uq_build_task_active_spec_hash
    ON image.build_task (tenant_id, spec_hash)
    WHERE deleted = 0 AND spec_hash IS NOT NULL
      AND status IN ('pending', 'queued', 'running', 'paused', 'cancelling');
COMMENT ON INDEX image.uq_build_task_active_spec_hash IS '同租户+spec_hash 活动任务唯一（幂等去重）';
