-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V3：M0a 文生图异步卡片

CREATE TABLE chat_image_task (
  id               BIGINT       PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL DEFAULT 0,
  conversation_id  BIGINT       NOT NULL,
  message_id       BIGINT       NOT NULL,
  prompt           TEXT         NOT NULL,
  negative_prompt  TEXT,
  model_id         VARCHAR(128),
  base_model_id    BIGINT,
  variant_id       BIGINT,
  width            INT,
  height           INT,
  steps            INT,
  provider_task_id BIGINT,
  status           VARCHAR(32)  NOT NULL,
  progress         INT          NOT NULL DEFAULT 0,
  phase            VARCHAR(64),
  attachment_id    BIGINT,
  error_code       VARCHAR(64),
  error_message    VARCHAR(512),
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  finished_at      TIMESTAMPTZ
);
COMMENT ON TABLE  chat_image_task IS '对话文生图任务（异步卡片）';
COMMENT ON COLUMN chat_image_task.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_image_task.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_image_task.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_image_task.message_id IS '图片卡片消息 ID';
COMMENT ON COLUMN chat_image_task.prompt IS '正向提示词';
COMMENT ON COLUMN chat_image_task.negative_prompt IS '负向提示词';
COMMENT ON COLUMN chat_image_task.model_id IS 'imagegen 模型标识';
COMMENT ON COLUMN chat_image_task.base_model_id IS '基模 ID';
COMMENT ON COLUMN chat_image_task.variant_id IS '变体 ID';
COMMENT ON COLUMN chat_image_task.width IS '宽度';
COMMENT ON COLUMN chat_image_task.height IS '高度';
COMMENT ON COLUMN chat_image_task.steps IS '步数';
COMMENT ON COLUMN chat_image_task.provider_task_id IS 'serving imagegen 任务 ID';
COMMENT ON COLUMN chat_image_task.status IS '状态：queued / running / succeeded / failed / cancelled';
COMMENT ON COLUMN chat_image_task.progress IS '进度 0-100';
COMMENT ON COLUMN chat_image_task.phase IS '阶段';
COMMENT ON COLUMN chat_image_task.attachment_id IS 'chat 图片附件 ID';
COMMENT ON COLUMN chat_image_task.error_code IS '失败错误码';
COMMENT ON COLUMN chat_image_task.error_message IS '失败原因';
COMMENT ON COLUMN chat_image_task.created_at IS '创建时间';
COMMENT ON COLUMN chat_image_task.updated_at IS '更新时间';
COMMENT ON COLUMN chat_image_task.finished_at IS '结束时间';
CREATE INDEX idx_chat_image_task_message ON chat_image_task (tenant_id, message_id);
COMMENT ON INDEX idx_chat_image_task_message IS '按消息查图片任务';
CREATE INDEX idx_chat_image_task_conv ON chat_image_task (tenant_id, conversation_id, created_at);
COMMENT ON INDEX idx_chat_image_task_conv IS '按会话查图片任务';
