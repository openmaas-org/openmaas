-- 术语统一：知识库正文中的「基模」→「基座模型」（zh-CN / zh-TW）
UPDATE kb_entry_i18n SET title = replace(title, '基模', '基座模型'), content = replace(content, '基模', '基座模型')
 WHERE locale IN ('zh-CN', 'zh-TW') AND (title LIKE '%基模%' OR content LIKE '%基模%');
