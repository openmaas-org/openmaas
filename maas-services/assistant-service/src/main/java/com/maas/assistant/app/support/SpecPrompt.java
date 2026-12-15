/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

import java.util.List;

/** 镜像规约（ImageSpec）智伴提示构建（纯函数，便于测试）。 */
public final class SpecPrompt {

    private static final String SCHEMA = """
            输出必须符合 ImageSpec（apiVersion=image.maas.io/v1，kind=ImageSpec）：
            - metadata.name（小写字母/数字/中划线，<=63）
            - spec.baseImage（本地规范化引用 public/base/<category>/<image>:<tag>，category 为小写 slug，如 os/hardware/framework/runtime；引擎 public/engine/<name>；建议 @sha256:<64hex>）、spec.platforms（linux/amd64|linux/arm64）
            - spec.build.mode（structured|dockerfile）
            - spec.build：systemPackages[]、python{version,packageManager(pip|conda),channels[],indexUrl,requirements[]}、
              frameworks[]{name,version,source,installOptions,method(pip|conda)}、pip[]{name,version}、
              files[]{source|content,dest(绝对路径),mode}、env{}、entrypoint[]、cmd[]
            - spec.postBuild[]{command|shell}（互斥）、spec.healthcheck{test(以CMD/CMD-SHELL/NONE开头),interval,timeout,retries,startPeriod}
            - spec.tags[]、spec.license、spec.source(mirror|rebuild|self-built)
            约束：框架版本后缀（+cuXXX/+rocmX.Y/+cpu）必须与 baseImage 加速器一致；
            不确定的字段请省略；healthcheck 若输出则 test 至少一项（不要空数组）；只输出能被解析的 JSON。
            """;

    private SpecPrompt() {
    }

    /** system 提示。 */
    public static String system(String action) {
        String base = "你是 AI-MaaS 平台的镜像规约（ImageSpec）专家。\n" + SCHEMA;
        if ("explain".equals(action)) {
            return base + "\n用简洁中文解释规约字段与含义，不要输出 JSON。";
        }
        return base + "\n只输出一个 JSON 对象：不要 Markdown 代码块、不要多余解释。";
    }

    /** user 提示。 */
    public static String user(String action, String requirement, String spec, List<String> errors) {
        StringBuilder sb = new StringBuilder();
        if ("fix".equals(action)) {
            sb.append("请修复以下 ImageSpec，使其通过校验：\n```\n").append(nvl(spec)).append("\n```\n");
            if (errors != null && !errors.isEmpty()) {
                sb.append("校验错误：\n");
                errors.forEach(e -> sb.append("- ").append(e).append('\n'));
            }
        } else if ("explain".equals(action)) {
            sb.append("请解释以下 ImageSpec：\n```\n").append(nvl(spec)).append("\n```\n");
        } else {
            sb.append("请根据需求生成 ImageSpec：\n").append(nvl(requirement)).append('\n');
            if (spec != null && !spec.isBlank()) {
                sb.append("可参考当前规约：\n```\n").append(spec).append("\n```\n");
            }
        }
        return sb.toString();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
