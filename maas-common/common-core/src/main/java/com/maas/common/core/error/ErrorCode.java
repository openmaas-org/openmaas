/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.error;

/**
 * 平台统一错误码。
 *
 * <p>分层：common-core —— 仅依赖 JDK，HTTP 状态码映射在 common-web 中完成。</p>
 * <p>约定：业务码集中定义，禁止在业务代码中散落魔法数字；0 表示成功。</p>
 */
public enum ErrorCode {

    /** 成功。 */
    OK(0, "成功"),

    /** 参数校验失败。 */
    INVALID_PARAM(40000, "参数校验失败"),

    /** 资源不存在。 */
    NOT_FOUND(40400, "资源不存在"),

    /** 同名同权重格式的基模已存在。 */
    BASE_MODEL_DUPLICATE(40901, "同名同权重格式基模已存在"),

    /** 该基模已有进行中的拉取任务（并发防重）。 */
    PULL_TASK_ACTIVE(40902, "该基模已有进行中的拉取任务"),

    /** 同名同版本数据集已存在。 */
    DATASET_DUPLICATE(40904, "同名同版本数据集已存在"),

    /** 拉取任务已结束，不可取消。 */
    PULL_TASK_NOT_CANCELLABLE(40903, "任务已结束，无法取消"),

    /** 基模状态或来源信息不允许拉取。 */
    BASE_MODEL_NOT_PULLABLE(41000, "基模状态或来源信息不允许拉取"),

    /** 训练任务引用的基模/数据集不存在或不可用。 */
    CATALOG_ITEM_UNAVAILABLE(41001, "引用的基模或数据集不存在或不可用"),

    /** 训练超参未通过配方 schema 校验。 */
    TRAINING_HYPERPARAM_INVALID(42201, "训练超参校验失败"),

    /** 训练指定变体不存在或不可调度。 */
    TRAINING_VARIANT_UNSCHEDULABLE(42202, "训练变体不可用（不存在或不可调度）"),

    /** 训练引用的数据集不可用（未就绪）。 */
    TRAINING_DATASET_UNAVAILABLE(42203, "训练数据集不可用"),

    /** 训练输出名/输出路径非法。 */
    TRAINING_OUTPUT_INVALID(42204, "训练输出名或输出路径非法"),

    /** 无在线计算节点可运行训练作业（容器化）。 */
    TRAINING_NO_ONLINE_NODE(42205, "无在线计算节点可运行训练作业"),

    /** 当前任务状态下该字段不可编辑。 */
    TRAINING_FIELD_NOT_EDITABLE(42207, "当前状态下该字段不可编辑"),

    /** 未认证（缺少或非法凭据）。 */
    UNAUTHORIZED(40100, "未认证"),

    /** 无权限访问。 */
    FORBIDDEN(40300, "无权访问"),

    /** 推理 worker 已被其他端点占用。 */
    INFERENCE_ENDPOINT_BUSY(40905, "推理 worker 已被其他端点占用"),

    /** 制品未通过发布门禁（评测/Model Card）。 */
    ARTIFACT_RELEASE_GATE_FAILED(40906, "制品未通过发布门禁"),

    /** 模型体验调用额度已用完。 */
    MODEL_SERVICE_QUOTA_EXCEEDED(42901, "模型体验调用额度已用完"),

    /** 图像生成任务队列已满（背压）。 */
    IMAGEGEN_QUEUE_FULL(42900, "图像生成任务队列已满"),
    GPU_QUEUE_FULL(42904, "GPU 准入队列已满"),

    /** GPU 租约排队超过最大等待时间。 */
    GPU_LEASE_QUEUE_TIMEOUT(50305, "GPU 租约排队超时"),

    /** GPU Governor 请求超时。 */
    GPU_LEASE_GOVERNOR_TIMEOUT(50306, "GPU 调度响应超时"),

    /** GPU 租约释放确认超时。 */
    GPU_LEASE_RELEASE_TIMEOUT(50307, "GPU 租约释放确认超时"),

    /** GPU 租约进入孤儿状态。 */
    GPU_LEASE_ORPHANED(40915, "GPU 租约需要确认"),

    /** 图像生成任务当前状态不可取消。 */
    IMAGEGEN_TASK_NOT_CANCELLABLE(40907, "图像生成任务当前状态不可取消"),

    /** 图像任务租约/worker 不匹配。 */
    IMAGEGEN_TASK_LEASE_INVALID(40908, "图像生成任务租约无效"),

    /** 在线 imagegen worker 均不支持任务要求的尺寸/LoRA/采样器。 */
    IMAGEGEN_NO_CAPABLE_WORKER(42206, "没有支持该参数的图像生成 worker"),

    /** imagegen worker 正在生成，暂不可卸载/mark。 */
    IMAGEGEN_WORKER_BUSY(40909, "图像生成 worker 正在生成，暂不可释放显存"),

    /** 数据唯一约束冲突（数据库层兜底，如并发写入触发唯一索引）。 */
    DATA_CONFLICT(40900, "数据冲突，请检查唯一性约束"),

    /** 模型服务尚未加载/预热完成。 */
    MODEL_SERVICE_NOT_READY(50301, "模型服务正在准备，请稍后重试"),

    /** 模型服务不可用。 */
    MODEL_SERVICE_UNAVAILABLE(50300, "模型服务暂时不可用"),

    /** 上游模型运行时异常。 */
    MODEL_SERVICE_UPSTREAM_ERROR(50200, "模型服务返回异常"),

    /** 任务已取消。 */
    MODEL_SERVICE_CANCELLED(40913, "操作已取消"),

    /** 当前用户已有语音任务。 */
    SPEECH_BUSY(42903, "当前已有语音任务，请稍后重试"),

    /** 会话已有进行中的对话。 */
    CHAT_TURN_BUSY(40911, "会话正在回复中，请稍后重试"),

    /** 未配置对话模型或 API Key。 */
    CHAT_LLM_NOT_CONFIGURED(50302, "未配置对话模型，请联系管理员"),

    /** 产物已过期或删除。 */
    MODEL_SERVICE_ARTIFACT_EXPIRED(41002, "结果已过期，无法再获取"),

    /** 训练任务不存在。 */
    TRAINING_JOB_NOT_FOUND(40410, "训练任务不存在"),

    /** 训练任务已结束，当前操作不受支持。 */
    TRAINING_JOB_TERMINAL(40910, "训练任务已结束，当前操作不受支持"),

    /** 训练任务当前状态不允许该操作。 */
    TRAINING_JOB_STATE(40912, "训练任务当前状态不允许该操作"),

    /** 训练任务名称为空。 */
    TRAINING_NAME_REQUIRED(42210, "任务名不能为空"),

    /** 推理实例不存在。 */
    INFERENCE_ENDPOINT_NOT_FOUND(40420, "推理实例不存在"),

    /** 压缩方案不存在。 */
    COMPRESS_PLAN_NOT_FOUND(40430, "压缩方案不存在"),

    /** 压缩任务不存在。 */
    COMPRESS_JOB_NOT_FOUND(40431, "压缩任务不存在"),

    /** 压缩方案缺少校准数据集。 */
    COMPRESS_CALIBRATION_REQUIRED(42220, "AWQ/GPTQ/剪枝需要校准数据集"),

    /** 压缩方案当前状态不允许该操作。 */
    COMPRESS_PLAN_STATE(40920, "压缩方案当前状态不允许该操作"),

    /** 压缩方案结构非法。 */
    COMPRESS_PLAN_INVALID(42221, "压缩方案结构非法"),

    /** 数据集不存在。 */
    DATASET_NOT_FOUND(40440, "数据集不存在"),

    /** 数据集版本当前状态不允许该操作。 */
    DATASET_VERSION_STATE(40940, "数据集版本当前状态不允许该操作"),

    /** 基模不存在。 */
    BASE_MODEL_NOT_FOUND(40450, "基模不存在"),

    /** 拉取任务不存在。 */
    PULL_TASK_NOT_FOUND(40451, "拉取任务不存在"),

    /** 扫描任务不存在。 */
    SCAN_TASK_NOT_FOUND(40452, "扫描任务不存在"),

    /** 尚未拉取，无法执行分析。 */
    BASE_MODEL_NOT_PULLED(41010, "尚未拉取，无法分析"),

    /** 压缩执行器未启用。 */
    COMPRESS_EXECUTOR_DISABLED(50308, "压缩执行器未启用"),

    /** 数据集任务当前状态不允许该操作。 */
    DATASET_TASK_STATE(40941, "数据集任务当前状态不允许该操作"),

    /** 数据集当前类型或状态不允许该操作。 */
    DATASET_OPERATION_NOT_ALLOWED(40942, "数据集当前类型或状态不允许该操作"),

    /** 基模已废弃，不可用于该操作。 */
    BASE_MODEL_DEPRECATED(41011, "基模已废弃，不可用于该操作"),

    /** 系统内部错误。 */
    INTERNAL_ERROR(50000, "系统内部错误");

    /** 业务错误码。 */
    private final int code;

    /** 默认中文提示。 */
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    /** 返回业务错误码。 */
    public int code() {
        return code;
    }

    /** 返回默认中文提示。 */
    public String message() {
        return message;
    }
}
