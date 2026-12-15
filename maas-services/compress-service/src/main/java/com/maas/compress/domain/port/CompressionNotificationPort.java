package com.maas.compress.domain.port;

/** 压缩方案终态通知端口。 */
public interface CompressionNotificationPort {

    /** 计划完成/失败时通知触发用户。 */
    void planFinished(Long tenantId, Long userId, Long planId, String status, String error);

    /** 清理任务完成/失败/阻断时通知请求用户。 */
    void cleanupFinished(Long tenantId, String userId, Long cleanupId, String status, String message);
}
