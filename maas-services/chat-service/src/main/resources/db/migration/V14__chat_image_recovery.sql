-- 图片任务恢复所需的任务发起人；服务重启后以发起人身份查询 imagegen 任务。
ALTER TABLE chat.chat_image_task ADD COLUMN created_by_user_id BIGINT;
COMMENT ON COLUMN chat.chat_image_task.created_by_user_id IS '任务发起用户 ID（恢复时查询 provider 使用）';

UPDATE chat.chat_image_task t
   SET created_by_user_id = c.owner_user_id
  FROM chat.chat_conversation c
 WHERE c.id = t.conversation_id
   AND t.created_by_user_id IS NULL;
