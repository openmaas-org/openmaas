-- 元境中英双语：参与者语言、用户人设、消息源语言与译文。
ALTER TABLE chat_agent_profile
  ADD COLUMN native_language VARCHAR(16) NOT NULL DEFAULT 'zh-CN',
  ADD COLUMN secondary_language VARCHAR(16),
  ADD COLUMN secondary_voice_id VARCHAR(64);
COMMENT ON COLUMN chat_agent_profile.native_language IS '角色母语（BCP-47）';
COMMENT ON COLUMN chat_agent_profile.secondary_language IS '角色第二语言（BCP-47）';
COMMENT ON COLUMN chat_agent_profile.secondary_voice_id IS '角色第二语言音色（可选）';

ALTER TABLE chat_user_preference
  ADD COLUMN native_language VARCHAR(16) NOT NULL DEFAULT 'zh-CN',
  ADD COLUMN secondary_language VARCHAR(16) DEFAULT 'en-US',
  ADD COLUMN user_persona TEXT,
  ADD COLUMN auto_translate BOOLEAN NOT NULL DEFAULT true;
COMMENT ON COLUMN chat_user_preference.native_language IS '用户母语（BCP-47）';
COMMENT ON COLUMN chat_user_preference.secondary_language IS '用户第二语言（BCP-47）';
COMMENT ON COLUMN chat_user_preference.user_persona IS '用户对话人设/背景';
COMMENT ON COLUMN chat_user_preference.auto_translate IS '是否自动翻译跨语言消息';

ALTER TABLE chat_conversation
  ADD COLUMN auto_translate BOOLEAN NOT NULL DEFAULT true,
  ADD COLUMN auto_speak BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN chat_conversation.auto_translate IS '会话自动翻译开关';
COMMENT ON COLUMN chat_conversation.auto_speak IS '会话自动播报开关';

ALTER TABLE chat_message ADD COLUMN language VARCHAR(16) NOT NULL DEFAULT 'zh-CN';
COMMENT ON COLUMN chat_message.language IS '消息源语言（BCP-47）';

UPDATE chat_agent_profile p
   SET native_language = 'en-US', secondary_language = 'zh-CN'
  FROM chat_participant c
 WHERE c.id = p.participant_id
   AND c.code = 'english';

UPDATE chat_message m
   SET language = 'en-US'
  FROM chat_participant p
 WHERE p.id = m.sender_participant_id
   AND p.code = 'english'
   AND m.language = 'zh-CN';

CREATE TABLE chat_message_translation (
  id               BIGINT       PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL DEFAULT 0,
  conversation_id  BIGINT       NOT NULL,
  message_id       BIGINT       NOT NULL,
  source_language  VARCHAR(16)  NOT NULL,
  target_language  VARCHAR(16)  NOT NULL,
  content          TEXT         NOT NULL,
  status           VARCHAR(16)  NOT NULL DEFAULT 'READY',
  engine           VARCHAR(64),
  error_message    VARCHAR(512),
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_message_translation IS '消息译文（原文不可变，按目标语言一行）';
COMMENT ON COLUMN chat_message_translation.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_message_translation.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_message_translation.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_message_translation.message_id IS '消息 ID';
COMMENT ON COLUMN chat_message_translation.source_language IS '源语言（BCP-47）';
COMMENT ON COLUMN chat_message_translation.target_language IS '目标语言（BCP-47）';
COMMENT ON COLUMN chat_message_translation.content IS '译文';
COMMENT ON COLUMN chat_message_translation.status IS 'PENDING / READY / FAILED';
COMMENT ON COLUMN chat_message_translation.engine IS '翻译引擎/模式';
COMMENT ON COLUMN chat_message_translation.error_message IS '失败原因（不含原文）';
CREATE UNIQUE INDEX uk_chat_message_translation_target
  ON chat_message_translation (message_id, target_language);
CREATE INDEX idx_chat_message_translation_conv
  ON chat_message_translation (tenant_id, conversation_id, message_id);
