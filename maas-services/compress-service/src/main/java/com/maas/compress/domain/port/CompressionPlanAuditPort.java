package com.maas.compress.domain.port;

import java.util.Map;

/** Plan 操作审计端口；best-effort 写入 admin.audit_log。 */
public interface CompressionPlanAuditPort {

    /** 记录 Plan 操作。 */
    void record(String action, Long planId, Map<String, Object> detail);
}
