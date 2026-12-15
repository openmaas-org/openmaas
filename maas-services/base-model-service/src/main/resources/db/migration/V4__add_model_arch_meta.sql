-- 基座模型架构元数据（显存/内存估算所需，P2）
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS num_layers   INTEGER;
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS num_kv_heads INTEGER;
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS head_dim     INTEGER;
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS hidden_size  INTEGER;
COMMENT ON COLUMN base_model.num_layers   IS 'Transformer 层数（估算用）';
COMMENT ON COLUMN base_model.num_kv_heads IS 'KV 注意力头数（估算用）';
COMMENT ON COLUMN base_model.head_dim     IS '注意力头维度（估算用）';
COMMENT ON COLUMN base_model.hidden_size  IS '隐藏层维度（估算用）';
