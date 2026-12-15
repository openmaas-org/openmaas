/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 *
 * <p>分层：common-web（adapter 横切）。把异常统一转换为 {@link Result}，并映射 HTTP 状态码。</p>
 * <p>原则：业务异常返回 4xx 与具体错误码；未知异常返回 500 且不泄露堆栈给调用方。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理业务异常。
     *
     * <p>HTTP 状态码由错误码区间映射，响应体保留细粒度业务码。</p>
     *
     * @param ex 业务异常
     * @return 统一失败响应
     */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> handleBizException(BizException ex) {
        ErrorCode code = ex.getErrorCode();
        return ResponseEntity.status(httpStatusOf(code)).body(Result.fail(code, ex.getMessage()));
    }

    /**
     * 处理请求体参数校验失败（@Valid）。
     *
     * @param ex 校验异常
     * @return 40000 + 字段错误摘要
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleBodyValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest()
                .body(Result.fail(ErrorCode.INVALID_PARAM, detail));
    }

    /**
     * 处理方法参数校验失败（@Validated + @RequestParam/@PathVariable）。
     *
     * @param ex 约束违反异常
     * @return 40000
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        return ResponseEntity.badRequest()
                .body(Result.fail(ErrorCode.INVALID_PARAM, ex.getMessage()));
    }

    /**
     * 兜底处理未知异常。
     *
     * <p>记录堆栈但不回传细节，避免泄露内部实现。</p>
     *
     * @param ex 未知异常
     * @return 50000
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknown(Exception ex) {
        // 客户端断开（SSE/流式响应，Broken pipe/Connection reset）属正常，降为 debug，避免错误堆栈刷屏
        if (isClientAbort(ex)) {
            log.debug("client disconnected: {}", ex.getMessage());
            return ResponseEntity.status(499).build();
        }
        log.error("unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.fail(ErrorCode.INTERNAL_ERROR));
    }

    /** 判断异常链是否为客户端主动断开连接。 */
    private boolean isClientAbort(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            String name = t.getClass().getName();
            if (name.contains("ClientAbort") || name.contains("AsyncRequestNotUsable")) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null && (msg.contains("Broken pipe")
                    || msg.contains("Connection reset")
                    || msg.contains("connection was aborted"))) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /**
     * 处理数据库唯一约束冲突（应用层预检查的兜底，防并发放大）。
     *
     * @param ex 重复键异常
     * @return 40900 + 409
     */
    @ExceptionHandler(org.springframework.dao.DuplicateKeyException.class)
    public ResponseEntity<Result<Void>> handleDuplicateKey(
            org.springframework.dao.DuplicateKeyException ex) {
        log.warn("duplicate key conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.fail(ErrorCode.DATA_CONFLICT));
    }

    /** 将错误码映射为 HTTP 状态码。 */
    private HttpStatus httpStatusOf(ErrorCode code) {
        return switch (code) {
            case INVALID_PARAM -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case BASE_MODEL_DUPLICATE, PULL_TASK_ACTIVE, PULL_TASK_NOT_CANCELLABLE,
                 BASE_MODEL_NOT_PULLABLE, DATA_CONFLICT, DATASET_DUPLICATE,
                 CATALOG_ITEM_UNAVAILABLE, INFERENCE_ENDPOINT_BUSY,
                 ARTIFACT_RELEASE_GATE_FAILED, IMAGEGEN_TASK_NOT_CANCELLABLE,
                 IMAGEGEN_TASK_LEASE_INVALID, CHAT_TURN_BUSY -> HttpStatus.CONFLICT;
            case TRAINING_HYPERPARAM_INVALID, TRAINING_VARIANT_UNSCHEDULABLE,
                 TRAINING_DATASET_UNAVAILABLE, TRAINING_OUTPUT_INVALID,
                 TRAINING_NO_ONLINE_NODE, TRAINING_FIELD_NOT_EDITABLE,
                 IMAGEGEN_NO_CAPABLE_WORKER -> HttpStatus.UNPROCESSABLE_ENTITY;
            case IMAGEGEN_QUEUE_FULL, MODEL_SERVICE_QUOTA_EXCEEDED, SPEECH_BUSY ->
                    HttpStatus.TOO_MANY_REQUESTS;
            case MODEL_SERVICE_NOT_READY, MODEL_SERVICE_UNAVAILABLE,
                 CHAT_LLM_NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            case MODEL_SERVICE_UPSTREAM_ERROR -> HttpStatus.BAD_GATEWAY;
            case MODEL_SERVICE_CANCELLED -> HttpStatus.CONFLICT;
            case MODEL_SERVICE_ARTIFACT_EXPIRED -> HttpStatus.GONE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    /** 格式化字段校验错误：字段名: 提示。 */
    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }
}
