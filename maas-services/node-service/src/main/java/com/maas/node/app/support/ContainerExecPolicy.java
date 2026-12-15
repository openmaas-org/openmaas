/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 容器命令执行安全策略（开关/长度/黑名单/超时钳制）。 */
@Component
public class ContainerExecPolicy {

    private final boolean enabled;
    private final int maxLength;
    private final int minTimeout;
    private final int maxTimeout;
    private final List<Pattern> deny;
    private final boolean fileEnabled;
    private final long fileMaxBytes;

    public ContainerExecPolicy(@Value("${maas.node.exec.enabled:true}") boolean enabled,
                               @Value("${maas.node.exec.max-length:2000}") int maxLength,
                               @Value("${maas.node.exec.min-timeout-seconds:1}") int minTimeout,
                               @Value("${maas.node.exec.max-timeout-seconds:60}") int maxTimeout,
                               @Value("${maas.node.exec.deny-patterns:}") String denyPatterns,
                               @Value("${maas.node.exec.file-enabled:true}") boolean fileEnabled,
                               @Value("${maas.node.exec.file-max-bytes:536870912}") long fileMaxBytes) {
        this.enabled = enabled;
        this.maxLength = maxLength;
        this.minTimeout = Math.max(1, minTimeout);
        this.maxTimeout = Math.max(this.minTimeout, maxTimeout);
        this.fileEnabled = fileEnabled;
        this.fileMaxBytes = Math.max(1, fileMaxBytes);
        this.deny = new ArrayList<>();
        String configured = denyPatterns;
        if (configured == null || configured.isBlank()) {
            configured = String.join(",", List.of(
                    "rm\\s+-rf\\s+/", "mkfs", "dd\\s+if=", "shutdown", "reboot",
                    ":\\(\\)\\s*\\{", ">\\s*/dev/sd", "chmod\\s+-R\\s+777\\s+/"));
        }
        for (String p : configured.split(",")) {
            if (!p.isBlank()) {
                this.deny.add(Pattern.compile(p.trim()));
            }
        }
    }

    /**
     * 校验文件传输（开关/路径/大小）。
     *
     * @param path 目标/源路径
     * @param size 期望字节数（可空）
     */
    public void validateFile(String path, Long size) {
        if (!fileEnabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "容器文件传输已禁用");
        }
        if (path == null || path.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "路径不能为空");
        }
        if (size != null && size > fileMaxBytes) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "文件超过上限 " + (fileMaxBytes / 1024 / 1024) + "MB");
        }
    }

    /** 文件传输是否启用。 */
    public boolean fileEnabled() {
        return fileEnabled;
    }

    /** 单文件最大字节数。 */
    public long fileMaxBytes() {
        return fileMaxBytes;
    }

    /**
     * 校验并返回钳制后的超时。
     *
     * @param command        命令
     * @param timeoutSeconds 期望超时（可空）
     * @return 生效超时（秒）
     */
    public int validate(String command, Integer timeoutSeconds) {
        if (!enabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "容器命令执行已禁用");
        }
        if (command == null || command.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "命令不能为空");
        }
        if (command.length() > maxLength) {
            throw new BizException(ErrorCode.INVALID_PARAM, "命令过长");
        }
        for (Pattern p : deny) {
            if (p.matcher(command).find()) {
                throw new BizException(ErrorCode.INVALID_PARAM, "命令被安全策略拒绝");
            }
        }
        int t = timeoutSeconds == null ? minTimeout : timeoutSeconds;
        return Math.min(maxTimeout, Math.max(minTimeout, t));
    }
}
