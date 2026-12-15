-- 托管历史痕迹：开始/结束锚定到消息序号，并持久化结束原因。
ALTER TABLE chat.chat_delegation
  ADD COLUMN start_message_seq BIGINT,
  ADD COLUMN end_message_seq BIGINT,
  ADD COLUMN end_reason VARCHAR(160);
COMMENT ON COLUMN chat.chat_delegation.start_message_seq IS '托管开始时的最后消息序号（时间线锚点）';
COMMENT ON COLUMN chat.chat_delegation.end_message_seq IS '托管结束时的最后消息序号（时间线锚点）';
COMMENT ON COLUMN chat.chat_delegation.end_reason IS '托管结束原因（展示/审计）';

UPDATE chat.chat_delegation d
   SET start_message_seq = COALESCE((
       SELECT MAX(m.seq) FROM chat.chat_message m
        WHERE m.conversation_id = d.conversation_id
          AND m.deleted = 0
          AND m.created_at <= d.started_at), 0);

UPDATE chat.chat_delegation d
   SET end_message_seq = COALESCE((
       SELECT MAX(m.seq) FROM chat.chat_message m
        WHERE m.conversation_id = d.conversation_id
          AND m.deleted = 0
          AND m.created_at <= d.ended_at), d.start_message_seq)
 WHERE d.ended_at IS NOT NULL;

UPDATE chat.chat_delegation
   SET end_reason = CASE status
       WHEN 'EXPIRED' THEN '托管已到期'
       WHEN 'EXHAUSTED' THEN '托管轮次已用完'
       WHEN 'REVOKED' THEN '已接管会话'
       WHEN 'FAILED' THEN COALESCE(last_error, '托管失败')
       ELSE NULL END
 WHERE ended_at IS NOT NULL AND end_reason IS NULL;
