-- 语音 ASR 预授权：进程基础 CUDA context + SenseVoice 模型驻留
INSERT INTO gpu_reservation (id, tenant_id, runtime_type, reserved_mb, ttl_seconds, enabled)
VALUES (13003, 0, 'speech-asr-worker', 4096, 86400, TRUE)
ON CONFLICT (tenant_id, runtime_type) DO NOTHING;
