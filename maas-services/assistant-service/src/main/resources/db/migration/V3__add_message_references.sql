-- 智伴消息增加「参考来源」字段（知识库检索命中，JSON 数组文本）。
ALTER TABLE message ADD COLUMN references_json TEXT;
COMMENT ON COLUMN message.references_json IS '回答参考来源（知识库命中，JSON 数组：[{slug,title}]）';
