-- P4：镜像产物安全信息（SBOM/漏洞扫描/签名）与 GC 支持
ALTER TABLE image_artifact ADD COLUMN IF NOT EXISTS sbom_json TEXT;
ALTER TABLE image_artifact ADD COLUMN IF NOT EXISTS scan_json TEXT;
ALTER TABLE image_artifact ADD COLUMN IF NOT EXISTS signature VARCHAR(512);
COMMENT ON COLUMN image_artifact.sbom_json IS 'SBOM（CycloneDX JSON）';
COMMENT ON COLUMN image_artifact.scan_json IS '漏洞扫描摘要（Trivy/Grype JSON）';
COMMENT ON COLUMN image_artifact.signature IS '签名引用（cosign，可空）';
