-- V6: 单模型单活动任务兜底（DB 唯一约束；应用层已复用）
CREATE UNIQUE INDEX IF NOT EXISTS uk_model_pull_task_active
    ON model_pull_task (tenant_id, base_model_id)
    WHERE status IN ('pending', 'running') AND deleted = 0;
