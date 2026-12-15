package com.maas.basemodel.domain.vo;

/** 基模收尾扫描任务事件。 */
public enum AssetScanEvent {
    SUBMIT,
    ACCEPT,
    PROGRESS,
    COMPLETE,
    FAIL,
    CANCEL,
    RETRY,
    RETRY_EXHAUSTED
}
