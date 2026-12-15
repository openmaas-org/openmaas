-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V7：图片缩略图（真人上传/AI 配图共用）

ALTER TABLE chat_attachment ADD COLUMN thumbnail_bucket VARCHAR(128);
ALTER TABLE chat_attachment ADD COLUMN thumbnail_key VARCHAR(1024);
ALTER TABLE chat_attachment ADD COLUMN thumbnail_content_type VARCHAR(128);
ALTER TABLE chat_attachment ADD COLUMN thumbnail_bytes BIGINT;
COMMENT ON COLUMN chat_attachment.thumbnail_bucket IS '缩略图桶';
COMMENT ON COLUMN chat_attachment.thumbnail_key IS '缩略图对象 key';
COMMENT ON COLUMN chat_attachment.thumbnail_content_type IS '缩略图内容类型';
COMMENT ON COLUMN chat_attachment.thumbnail_bytes IS '缩略图字节数';
