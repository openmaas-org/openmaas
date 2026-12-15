package com.maas.image.app.support;

/** 镜像引用归一化工具。 */
public final class ImageRefs {

    private ImageRefs() {
    }

    /**
     * 归一化：去 registry 主机前缀与 tag，得到 RegistryClient 期望的仓库路径。
     *
     * @param repository 原始仓库（可能含 host:port 与 :tag）
     * @return 相对仓库路径
     */
    public static String repositoryOf(String repository) {
        if (repository == null || repository.isBlank()) {
            return repository;
        }
        String repo = repository;
        // 去主机前缀（首段含 . 或 : 或 localhost）
        int firstSlash = repo.indexOf('/');
        if (firstSlash > 0) {
            String first = repo.substring(0, firstSlash);
            if (first.contains(".") || first.contains(":") || "localhost".equals(first)) {
                repo = repo.substring(firstSlash + 1);
            }
        }
        // 去 tag（末段冒号后为 tag，且冒号在最后一个 '/' 之后）
        int slash = repo.lastIndexOf('/');
        int colon = repo.lastIndexOf(':');
        return colon > slash ? repo.substring(0, colon) : repo;
    }
}
