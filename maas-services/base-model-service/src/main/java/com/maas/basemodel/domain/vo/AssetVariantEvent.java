package com.maas.basemodel.domain.vo;

/** 基模变体资产事件。 */
public enum AssetVariantEvent {
    VERIFY,
    VERIFIED,
    SCANNED,
    METADATA_DONE,
    COMPLIANT,
    WARN,
    BLOCK,
    FAIL,
    RETRY,
    QUARANTINE,
    RESCAN,
    ABANDON
}
