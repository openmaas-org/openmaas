-- ASR 自动识别结果语言；显式语言任务可为空
ALTER TABLE speech_job ADD COLUMN detected_language VARCHAR(16);
COMMENT ON COLUMN speech_job.detected_language IS 'ASR 自动识别/引擎检测到的语言；显式任务通常为空';
