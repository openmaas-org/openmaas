-- 节点硬件能力快照（对齐 docs/protocol/runtime/hardware-capability.schema.json v1）
ALTER TABLE node ADD COLUMN IF NOT EXISTS capability_json TEXT;
COMMENT ON COLUMN node.capability_json IS '硬件能力快照 JSON（vendor/arch/驱动/统一内存/GTT/工具链就绪等）';
