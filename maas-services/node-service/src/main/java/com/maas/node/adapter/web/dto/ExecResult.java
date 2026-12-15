package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 容器命令执行结果。
 *
 * @param command  命令
 * @param stdout   标准输出
 * @param stderr   标准错误
 * @param exitCode 退出码
 */
@Schema(description = "容器命令执行结果")
public record ExecResult(String command, String stdout, String stderr, int exitCode) {
}
