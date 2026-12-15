-- 节点代理镜像摘要与版本更新时间（用于更新检测与展示）
ALTER TABLE node ADD COLUMN IF NOT EXISTS agent_digest VARCHAR(128);
ALTER TABLE node ADD COLUMN IF NOT EXISTS agent_updated_at TIMESTAMPTZ;
COMMENT ON COLUMN node.agent_digest     IS 'node-agent 镜像摘要（sha256:...，用于更新判定）';
COMMENT ON COLUMN node.agent_updated_at IS 'node-agent 版本更新时间（最近一次上报新版本/摘要的时间）';
ALTER TABLE node_event ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();
