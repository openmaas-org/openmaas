-- =============================================================
-- V3__speech_job_artifact_index.sql
-- 用途：TTS 产物 ID 查找与租户内唯一
-- =============================================================

CREATE UNIQUE INDEX uq_speech_job_artifact
  ON speech_job (tenant_id, artifact_id)
  WHERE artifact_id IS NOT NULL;
COMMENT ON INDEX uq_speech_job_artifact IS '租户内产物 ID 唯一；TTS 鉴权下载按 artifactId 反查';
