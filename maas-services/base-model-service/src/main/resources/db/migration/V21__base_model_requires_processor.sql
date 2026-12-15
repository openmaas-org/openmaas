-- 基模是否需要多模态 processor（图像/音频处理器）；仅加列，向后兼容
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS requires_processor boolean;

COMMENT ON COLUMN base_model.requires_processor IS '是否需要多模态 processor（图像/音频处理器），可空';
