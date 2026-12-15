package com.maas.compress.domain.port;

import java.util.Map;

/** 模板操作审计端口；实现方 best-effort 写入 admin.audit_log。 */
public interface CompressionTemplateAuditPort {

    /** 记录模板变更。 */
    void record(String action, Long templateId, Map<String, Object> detail);
}
