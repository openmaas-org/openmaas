-- 节点代理镜像引用（完整 host:port/repo:tag，用于展示旧版本镜像对比）
ALTER TABLE node ADD COLUMN IF NOT EXISTS agent_image VARCHAR(255);
COMMENT ON COLUMN node.agent_image IS 'node-agent 镜像引用（host:port/repo:tag，用于更新对比展示）';
