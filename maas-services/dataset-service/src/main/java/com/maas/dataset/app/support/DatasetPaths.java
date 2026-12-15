package com.maas.dataset.app.support;

import com.maas.dataset.domain.entity.Dataset;

/** 数据集存储路径工具：语义化 slug（优先仓库 ID，其次名称）。 */
public final class DatasetPaths {

    private DatasetPaths() {
    }

    /**
     * 语义化路径段：`<org>/<name>`（来源仓库 ID）或名称 slug。
     *
     * @param dataset 数据集
     * @return slug（保留 `/` 以体现 org/name）；均缺失回退 `unknown`
     */
    public static String slug(Dataset dataset) {
        String repo = dataset.getSourceRepoId();
        if (repo != null && !repo.isBlank()) {
            return sanitize(repo);
        }
        String name = dataset.getName();
        return sanitize(name == null || name.isBlank() ? "unknown" : name);
    }

    /** 清洗路径段：URL/绝对路径去协议或盘符并转安全字符；其余去空白、空格转 `-`。 */
    private static String sanitize(String raw) {
        String s = raw.trim().replaceAll("\\s+", "-");
        if (s.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            s = s.replaceFirst("(?i)^[a-z][a-z0-9+.-]*://", "");
            s = s.replaceAll("[?#].*$", "");
            s = s.replaceAll("/{2,}", "/").replaceAll("^/+|/+$", "");
            s = s.replaceAll("[^A-Za-z0-9._/-]", "-").replaceAll("-{2,}", "-");
            return s.isBlank() ? "http" : s;
        }
        // 本地绝对路径（Linux / Windows）→ 安全相对段
        if (s.startsWith("/") || s.startsWith("\\") || s.matches("(?i)^[a-z]:[\\\\/].*")) {
            s = s.replace('\\', '/').replaceAll("(?i)^[a-z]:", "")
                    .replaceAll("/{2,}", "/").replaceAll("^/+|/+$", "");
            s = s.replaceAll("[^A-Za-z0-9._/-]", "-").replaceAll("-{2,}", "-");
            return s.isBlank() ? "local" : s;
        }
        return s;
    }
}
