-- 扫描类型（结构扫描仅构件 / 安全扫描 SBOM+漏洞）
ALTER TABLE image_inspect_task ADD COLUMN IF NOT EXISTS scan_type VARCHAR(16) NOT NULL DEFAULT 'full';
COMMENT ON COLUMN image_inspect_task.scan_type IS '扫描类型：sbom=仅构件（结构扫描）、full=SBOM+漏洞（安全扫描）';

-- 镜像扫描结果（按主体保留最新一份 SBOM/漏洞明细）
CREATE TABLE IF NOT EXISTS image_scan (
    id              BIGINT PRIMARY KEY,
    tenant_id       BIGINT NOT NULL DEFAULT 0,
    subject_type    VARCHAR(16) NOT NULL,
    subject_id      BIGINT NOT NULL,
    scanner         VARCHAR(32),
    scanner_version VARCHAR(64),
    sbom_json       TEXT,
    scan_json       TEXT,
    status          VARCHAR(32),
    scanned_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted         SMALLINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_image_scan_subject ON image_scan (subject_type, subject_id) WHERE deleted = 0;
COMMENT ON TABLE image_scan IS '镜像扫描结果（SBOM/漏洞，按主体最新一份）';
COMMENT ON COLUMN image_scan.status IS '策略结果：scanned=通过、flagged=风险';
COMMENT ON COLUMN image_scan.scan_json IS '漏洞明细（Trivy JSON）';
COMMENT ON COLUMN image_scan.sbom_json IS 'SBOM（CycloneDX JSON）';
