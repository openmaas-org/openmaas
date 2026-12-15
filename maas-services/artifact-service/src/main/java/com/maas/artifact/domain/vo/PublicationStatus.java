package com.maas.artifact.domain.vo;

/** 公开发布状态。 */
public enum PublicationStatus {

    /** 草稿。 */
    DRAFT("draft"),
    /** 待审批。 */
    PENDING_APPROVAL("pending_approval"),
    /** 审批通过。 */
    APPROVED("approved"),
    /** 审批驳回。 */
    REJECTED("rejected"),
    /** 已导出。 */
    EXPORTED("exported"),
    /** 已发布。 */
    PUBLISHED("published");

    private final String wire;

    PublicationStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 由 wire 解析；未知返回 DRAFT。 */
    public static PublicationStatus fromWire(String value) {
        for (PublicationStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) return status;
        }
        return DRAFT;
    }
}
