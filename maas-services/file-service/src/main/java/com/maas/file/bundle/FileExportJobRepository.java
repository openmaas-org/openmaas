package com.maas.file.bundle;

import java.util.List;
import java.util.Optional;

/** 导出任务仓储。 */
public interface FileExportJobRepository {
    FileExportJob save(FileExportJob job);
    void update(FileExportJob job);
    Optional<FileExportJob> find(Long tenantId, String userId, Long id);
    Optional<FileExportJob> findById(Long id);
    List<FileExportJob> expired(int limit);
    void delete(Long id);
}
