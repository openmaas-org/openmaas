-- 默认会话标题同步为新姓名；管理员自定义标题不动。
UPDATE chat_conversation c
   SET title = '与' || p.display_name || '的对话'
  FROM chat_participant p
 WHERE p.id = c.bot_participant_id
   AND p.code IN ('legal', 'finance', 'english')
   AND c.title IN ('与法务顾问的对话', '与金融分析师的对话', '与英语陪练的对话');
