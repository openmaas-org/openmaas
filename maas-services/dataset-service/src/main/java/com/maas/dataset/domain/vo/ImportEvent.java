package com.maas.dataset.domain.vo;

/** 数据集导入任务事件（ADR-0013 命名规范）。 */
public enum ImportEvent {

    /** 提交（创建/重试受理）。 */
    SUBMIT,

    /** 执行器受理。 */
    ACCEPT,

    /** 进度上报。 */
    PROGRESS,

    /** 完成。 */
    COMPLETE,

    /** 失败。 */
    FAIL,

    /** 取消。 */
    CANCEL,

    /** 暂停（保留断点续传）。 */
    PAUSE,

    /** 恢复（从断点续传）。 */
    RESUME,

    /** 重试。 */
    RETRY,

    /** 重试耗尽放弃。 */
    RETRY_EXHAUSTED
}
