-- 量化位宽（none/4/8/16/32）
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS quant_bits VARCHAR(16);
COMMENT ON COLUMN base_model.quant_bits IS '量化位宽（none/4/8/16/32）';
