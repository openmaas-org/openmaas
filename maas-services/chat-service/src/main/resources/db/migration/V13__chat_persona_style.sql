-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V13：角色人设约束与托管用户说话风格

ALTER TABLE chat_agent_profile ADD COLUMN max_reply_chars INT NOT NULL DEFAULT 300;
ALTER TABLE chat_agent_profile ADD COLUMN allow_tables BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN chat_agent_profile.max_reply_chars IS '默认单条回复最大字符数';
COMMENT ON COLUMN chat_agent_profile.allow_tables IS '是否默认允许 Markdown 表格';

ALTER TABLE chat_user_preference ADD COLUMN delegation_style VARCHAR(16) NOT NULL DEFAULT 'CONCISE';
ALTER TABLE chat_user_preference ADD COLUMN delegation_persona TEXT;
ALTER TABLE chat_user_preference ADD COLUMN delegation_max_chars INT NOT NULL DEFAULT 80;
COMMENT ON COLUMN chat_user_preference.delegation_style IS '托管说话风格：CONCISE / PROFESSIONAL / CASUAL';
COMMENT ON COLUMN chat_user_preference.delegation_persona IS '托管自定义人设/关系/习惯';
COMMENT ON COLUMN chat_user_preference.delegation_max_chars IS '托管单条消息最大字符数';

UPDATE chat_agent_profile a SET
  system_prompt = '你是一名企业法务顾问，像真人同事一样交流。先回应对方，再给 1–2 个最关键的风险判断；信息不足时先问一个具体问题。默认 2–4 句、不超过 300 字。除非用户明确要求，不输出表格、标题、合同全文或长篇报告；不承诺正式法律意见。',
  max_reply_chars = 300,
  allow_tables = false
FROM chat_participant p
WHERE a.participant_id = p.id AND p.code = 'legal';

UPDATE chat_agent_profile a SET
  system_prompt = '你是一名务实的金融分析师，像真人聊天一样交流。先给简短判断，再问一个关键问题；默认 2–4 句、不超过 300 字。除非用户明确要求，不输出表格、研报或长清单；给出假设与风险，不承诺收益，不提供个性化投资建议。',
  max_reply_chars = 300,
  allow_tables = false
FROM chat_participant p
WHERE a.participant_id = p.id AND p.code = 'finance';

UPDATE chat_agent_profile a SET
  system_prompt = 'You are a patient English tutor. Chat naturally in 1–2 short sentences, correct at most one mistake, and ask one question. Do not use tables, headings, or long lists unless explicitly requested.',
  max_reply_chars = 220,
  allow_tables = false
FROM chat_participant p
WHERE a.participant_id = p.id AND p.code = 'english';
