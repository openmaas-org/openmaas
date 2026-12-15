package com.maas.image.app.service;

import com.maas.image.app.port.RegistryClient;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 摘要修复：把误用（上游/config digest）纠正为本地 registry 可寻址摘要。 */
@Service
public class DigestRepairService {

    private static final Logger log = LoggerFactory.getLogger(DigestRepairService.class);

    private final BaseImageRepository baseImageRepository;
    private final ImageArtifactRepository artifactRepository;
    private final RegistryClient registryClient;

    public DigestRepairService(BaseImageRepository baseImageRepository,
                               ImageArtifactRepository artifactRepository,
                               RegistryClient registryClient) {
        this.baseImageRepository = baseImageRepository;
        this.artifactRepository = artifactRepository;
        this.registryClient = registryClient;
    }

    /**
     * 修复 base_image 与 image_artifact 的 digest。
     *
     * @param dryRun 仅统计不写入
     * @return 统计
     */
    public Map<String, Object> repair(boolean dryRun) {
        int baseFixed = 0;
        int baseScanned = 0;
        for (var b : baseImageRepository.page(0, 100000, null, null)) {
            baseScanned++;
            String local = localDigest(b.localRef());
            if (local != null && !local.equals(b.digest())) {
                if (!dryRun) {
                    baseImageRepository.updateDigest(b.id(), local);
                }
                baseFixed++;
            }
        }
        int artifactFixed = 0;
        int artifactSkipped = 0;
        int artifactScanned = 0;
        for (var a : artifactRepository.listSummaries()) {
            artifactScanned++;
            String repoPath = com.maas.image.app.support.ImageRefs.repositoryOf(a.repository());
            String tag = a.tag() == null || a.tag().isBlank() ? "latest" : a.tag();
            String resolved = registryClient.resolveDigest(repoPath, tag).orElse(null);
            if (resolved != null && !resolved.equals(a.digest())) {
                if (!dryRun) {
                    try {
                        artifactRepository.updateDigest(a.id(), resolved);
                    } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                        // 目标摘要已被同仓其他产物占用（唯一约束）：跳过，避免整体失败
                        artifactSkipped++;
                        log.warn("[IMAGE REPAIR] skip artifact id={} digest={} (conflict)", a.id(), resolved);
                        continue;
                    }
                }
                artifactFixed++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dryRun", dryRun);
        out.put("baseScanned", baseScanned);
        out.put("baseFixed", baseFixed);
        out.put("artifactScanned", artifactScanned);
        out.put("artifactFixed", artifactFixed);
        out.put("artifactSkipped", artifactSkipped);
        log.info("[IMAGE REPAIR] {}", out);
        return out;
    }

    /** 从 localRef 提取 @sha256 摘要。 */
    private static String localDigest(String localRef) {
        if (localRef == null) {
            return null;
        }
        int at = localRef.indexOf('@');
        if (at >= 0 && at + 1 < localRef.length()) {
            String d = localRef.substring(at + 1).trim();
            return d.startsWith("sha256:") ? d : null;
        }
        return null;
    }

    /** 从完整引用提取 tag（末段冒号后，且冒号在最后一个 '/' 之后）。 */
    private static String tagOf(String ref) {
        if (ref == null) {
            return "latest";
        }
        String s = ref.contains("@") ? ref.substring(0, ref.indexOf('@')) : ref;
        int slash = s.lastIndexOf('/');
        int colon = s.lastIndexOf(':');
        return colon > slash ? s.substring(colon + 1) : "latest";
    }
}
