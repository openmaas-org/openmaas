-- 规约知识库命名规范更新（maas/flavor、public/base、public/engine、private/<tenantId>）
UPDATE kb_entry_i18n SET content = replace(content,
  'spec.baseImage 为 repo[:tag] 或 repo@digest',
  'spec.baseImage 为本地规范化引用 public/base/<category>/<image>:<tag>（category∈os|hardware|framework|runtime，引擎 public/engine/<name>），建议 @sha256:<digest>')
 WHERE locale = 'zh-CN' AND entry_id = 3001;
UPDATE kb_entry_i18n SET content = replace(content,
  'baseImage 非法：需 repo[:tag] 或 repo@sha256:<64hex>。',
  'baseImage 非法：需 public/base/<category>/<image>:<tag> 或 public/engine/<name>（建议 @sha256:<64hex>）。')
 WHERE locale = 'zh-CN' AND entry_id = 3005;
