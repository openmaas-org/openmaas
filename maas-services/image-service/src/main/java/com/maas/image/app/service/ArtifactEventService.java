package com.maas.image.app.service;

import com.maas.image.adapter.web.dto.ArtifactEventResponse;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.repository.ScannerTaskRepository;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 产物事件合流：构建状态转换 + 扫描任务生命周期。 */
@Service
public class ArtifactEventService {

    private final ImageArtifactRepository artifactRepository;
    private final BuildTaskEventRepository buildTaskEventRepository;
    private final ScannerTaskRepository scannerTaskRepository;

    public ArtifactEventService(ImageArtifactRepository artifactRepository,
                                BuildTaskEventRepository buildTaskEventRepository,
                                ScannerTaskRepository scannerTaskRepository) {
        this.artifactRepository = artifactRepository;
        this.buildTaskEventRepository = buildTaskEventRepository;
        this.scannerTaskRepository = scannerTaskRepository;
    }

    /**
     * 查询产物事件（时间升序）。
     *
     * @param id 产物 ID
     * @return 事件列表
     */
    public List<ArtifactEventResponse> list(Long id) {
        var artifact = artifactRepository.findById(id).orElse(null);
        if (artifact == null) {
            return List.of();
        }
        List<ArtifactEventResponse> events = new ArrayList<>();
        if (artifact.buildId() != null) {
            buildTaskEventRepository.listAfter(artifact.buildId(), 0L, 500).forEach(e -> {
                if (e.event() == null) {
                    return;  // 跳过日志/进度类事件，仅保留状态转换
                }
                events.add(new ArtifactEventResponse("build", e.event(), e.fromState(), e.toState(),
                        e.operator(), e.payload(), e.createdAt()));
            });
        }
        scannerTaskRepository.listBySubject("artifact", id).forEach(t -> {
            events.add(new ArtifactEventResponse("scan", "created", null, null, null,
                    t.scanType(), t.createdAt()));
            if (t.startedAt() != null) {
                events.add(new ArtifactEventResponse("scan", "running", null, null, t.nodeId(),
                        null, t.startedAt()));
            }
            if (t.finishedAt() != null) {
                events.add(new ArtifactEventResponse("scan", t.status(), null, null, t.nodeId(),
                        t.errorMessage(), t.finishedAt()));
            }
        });
        events.sort(Comparator.comparing(ArtifactEventResponse::at,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return events;
    }
}
