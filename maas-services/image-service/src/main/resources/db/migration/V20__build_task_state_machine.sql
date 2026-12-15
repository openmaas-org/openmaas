-- F1（ADR-0012）：构建任务状态机 —— 迁移与兼容基线（纯加列/索引/回填，不改行为）
-- build_task 新增列
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS spec_hash         VARCHAR(64);
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS reason            VARCHAR(32);
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS heartbeat_deadline TIMESTAMPTZ;
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS next_retry_at     TIMESTAMPTZ;
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS cancel_reason     VARCHAR(128);
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS cleanup_error     VARCHAR(128);
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS error_class       VARCHAR(16);
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS phase_started_at  TIMESTAMPTZ;
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS dependency_digests JSONB;
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS push_results       JSONB;
COMMENT ON COLUMN image.build_task.spec_hash IS '规约规范化哈希（spec 白名单字段）';
COMMENT ON COLUMN image.build_task.reason IS 'QUEUED 属性：ready/waiting_for_dependency/waiting_for_resource/paused';
COMMENT ON COLUMN image.build_task.heartbeat_deadline IS '心跳截止（持久化，跨实例对账）';
COMMENT ON COLUMN image.build_task.next_retry_at IS '下次可重试时间（退避）';
COMMENT ON COLUMN image.build_task.error_class IS '错误分型：retryable/fatal';
COMMENT ON COLUMN image.build_task.phase_started_at IS '当前 phase 起点（按 phase TTL 计时）';
COMMENT ON COLUMN image.build_task.dependency_digests IS 'PLANNING 锁定的依赖 digest 列表';
COMMENT ON COLUMN image.build_task.push_results IS '多仓库推送结果（repo→success/digest/error）';

-- 回填（幂等）
UPDATE image.build_task SET reason = 'ready' WHERE reason IS NULL;
UPDATE image.build_task SET phase_started_at = COALESCE(started_at, submitted_at, created_at)
WHERE phase_started_at IS NULL;
UPDATE image.build_task SET error_class = 'retryable' WHERE status = 'failed' AND error_class IS NULL;

-- 索引（唯一约束延后到 F6）
CREATE INDEX IF NOT EXISTS idx_build_task_retry ON image.build_task (status, next_retry_at);
CREATE INDEX IF NOT EXISTS idx_build_task_ttl ON image.build_task (status, phase_started_at);
CREATE INDEX IF NOT EXISTS idx_build_task_spec_hash ON image.build_task (tenant_id, spec_hash, status);

-- build_task_event 扩展（审计：转换/幂等/排序）
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS from_state      VARCHAR(16);
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS to_state        VARCHAR(16);
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS event           VARCHAR(32);
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS operator        VARCHAR(64);
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS detail          JSONB;
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS event_id        VARCHAR(64);
ALTER TABLE image.build_task_event ADD COLUMN IF NOT EXISTS sequence_number BIGINT;
COMMENT ON COLUMN image.build_task_event.event_id IS '幂等键（调用方 UUID）';
COMMENT ON COLUMN image.build_task_event.sequence_number IS '按 build_id 单调递增（排序）';

-- 回填 sequence_number（按 build_id 现有顺序）
UPDATE image.build_task_event e SET sequence_number = s.rn
FROM (SELECT id, row_number() OVER (PARTITION BY build_id ORDER BY id) AS rn
      FROM image.build_task_event) s
WHERE e.id = s.id AND e.sequence_number IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_build_task_event_seq
    ON image.build_task_event (build_id, sequence_number) WHERE sequence_number IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_build_task_event_eid
    ON image.build_task_event (build_id, event_id) WHERE event_id IS NOT NULL;
