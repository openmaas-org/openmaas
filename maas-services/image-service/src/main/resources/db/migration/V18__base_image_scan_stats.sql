-- 列表查询冗余统计列（避免逐行 COUNT/多表查询）
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS component_count     INT NOT NULL DEFAULT 0;
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS layer_count         INT NOT NULL DEFAULT 0;
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS vuln_count          INT NOT NULL DEFAULT 0;
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS scan_status         VARCHAR(32);
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS scanned_at          TIMESTAMPTZ;
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS content_scan_status VARCHAR(16);
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS content_scan_at     TIMESTAMPTZ;
COMMENT ON COLUMN image.base_image.component_count IS '构件总数（SBOM，冗余）';
COMMENT ON COLUMN image.base_image.layer_count IS '分层总数（结构分析，冗余）';
COMMENT ON COLUMN image.base_image.vuln_count IS '漏洞总数（安全扫描，冗余）';
COMMENT ON COLUMN image.base_image.scan_status IS '安全策略结果 scanned/flagged（冗余）';
COMMENT ON COLUMN image.base_image.scanned_at IS '结构分析时间（冗余）';
COMMENT ON COLUMN image.base_image.content_scan_status IS '安全扫描状态（冗余）';
COMMENT ON COLUMN image.base_image.content_scan_at IS '安全扫描完成时间（冗余）';

-- 回填：结构/策略
UPDATE image.base_image b SET layer_count = COALESCE(p.layer_count, 0), scanned_at = p.scanned_at,
       scan_status = p.scan_status
FROM image.image_profile p
WHERE p.subject_type = 'base' AND p.subject_id = b.id AND p.deleted = 0;

-- 回填：构件数
UPDATE image.base_image b SET component_count = c.cnt
FROM (SELECT p.subject_id, count(*) AS cnt
      FROM image.image_component cc JOIN image.image_profile p ON p.id = cc.profile_id
      WHERE p.subject_type = 'base' GROUP BY p.subject_id) c
WHERE c.subject_id = b.id;

-- 回填：安全扫描状态/时间（最新 full 任务）
UPDATE image.base_image b SET content_scan_status = t.status, content_scan_at = t.finished_at
FROM (SELECT DISTINCT ON (subject_id) subject_id, status, finished_at
      FROM image.image_inspect_task WHERE subject_type = 'base' AND scan_type = 'full'
      ORDER BY subject_id, id DESC) t
WHERE t.subject_id = b.id;

-- 扫描任务复合索引
CREATE INDEX IF NOT EXISTS idx_image_inspect_subject
    ON image.image_inspect_task (subject_type, subject_id, scan_type, id DESC);
