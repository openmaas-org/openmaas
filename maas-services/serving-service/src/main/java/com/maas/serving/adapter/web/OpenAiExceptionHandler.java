/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenAI 入口异常处理器：输出 OpenAI 标准 error 对象而非平台 Result 包装。
 *
 * <p>分层：adapter/web。仅作用于 OpenAiCompatibleController。</p>
 */
@RestControllerAdvice(assignableTypes = OpenAiCompatibleController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OpenAiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(OpenAiExceptionHandler.class);

    /**
     * 转换业务异常为 OpenAI error 响应。
     *
     * @param ex 业务异常
     * @return OpenAI 错误体
     */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<Map<String, Object>> handleBiz(BizException ex) {
        ErrorCode code = ex.getErrorCode();
        return switch (code) {
            case UNAUTHORIZED -> error(HttpStatus.UNAUTHORIZED, "invalid_api_key",
                    "invalid_request_error", ex.getMessage(), null);
            case FORBIDDEN -> error(HttpStatus.FORBIDDEN, "model_not_allowed",
                    "invalid_request_error", ex.getMessage(), null);
            case NOT_FOUND, INFERENCE_ENDPOINT_NOT_FOUND ->
                    error(HttpStatus.NOT_FOUND, "model_not_found",
                            "invalid_request_error", ex.getMessage(), "model");
            case INVALID_PARAM -> error(HttpStatus.BAD_REQUEST, "invalid_request",
                    "invalid_request_error", ex.getMessage(), null);
            default -> error(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error",
                    "server_error", ex.getMessage(), null);
        };
    }

    /**
     * 请求体 JSON 无法解析。
     *
     * @param ex 解析异常
     * @return 400 invalid_json
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleBadJson(HttpMessageNotReadableException ex) {
        return error(HttpStatus.BAD_REQUEST, "invalid_json", "invalid_request_error",
                "请求体不是合法 JSON", null);
    }

    /**
     * 兜底异常：不向调用方泄露堆栈。
     *
     * @param ex 未知异常
     * @return 500 server_error
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnknown(Exception ex) {
        log.error("[OPENAI] unhandled exception", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "server_error",
                "服务内部错误", null);
    }

    private ResponseEntity<Map<String, Object>> error(HttpStatus status, String code,
                                                      String type, String message, String param) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", message == null ? status.getReasonPhrase() : message);
        error.put("type", type);
        error.put("param", param);
        error.put("code", code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        return ResponseEntity.status(status).body(body);
    }
}
