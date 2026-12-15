-- C1（方案C）：内部命名统一为 scanner
ALTER TABLE IF EXISTS image.image_inspect_task RENAME TO scanner_task;
ALTER TABLE IF EXISTS image.image_scan RENAME TO scanner_result;
ALTER INDEX IF EXISTS image.idx_image_inspect_status RENAME TO idx_scanner_task_status;
ALTER INDEX IF EXISTS image.idx_image_inspect_subject RENAME TO idx_scanner_task_subject;
ALTER INDEX IF EXISTS image.uq_image_scan_subject RENAME TO uq_scanner_result_subject;
COMMENT ON TABLE image.scanner_task IS '镜像扫描任务（scanner 执行，原 image_inspect_task）';
COMMENT ON TABLE image.scanner_result IS '镜像扫描结果（SBOM/漏洞，原 image_scan）';
