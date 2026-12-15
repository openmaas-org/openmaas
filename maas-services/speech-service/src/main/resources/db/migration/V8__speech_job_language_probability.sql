-- ASR 检测语言置信度；SenseVoice 等不返回概率时为空。
ALTER TABLE speech_job ADD COLUMN detected_language_probability DOUBLE PRECISION;
COMMENT ON COLUMN speech_job.detected_language_probability IS 'ASR 检测语言置信度 0-1；未返回时为空';
