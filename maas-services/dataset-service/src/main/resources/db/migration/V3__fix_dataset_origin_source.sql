-- =============================================================
-- V3__fix_dataset_origin_source.sql
-- 用途：修正数据集来源语义并持久化登记仓库
--  1) origin 语义更新为「来源平台」（huggingface/modelscope/local/oss）
--  2) 新增 source_repo_id：登记时填入的仓库 ID（供后续导入使用）
--  3) 回填历史数据：
--     - origin：依据最近一次导入任务的 source 还原 huggingface/modelscope
--     - source_repo_id：依据最近一次导入任务的 repo_id 还原
-- =============================================================

ALTER TABLE dataset ADD COLUMN source_repo_id VARCHAR(256);
COMMENT ON COLUMN dataset.source_repo_id IS '登记来源仓库 ID（HF/ModelScope org/name），可空';

COMMENT ON COLUMN dataset.origin IS '来源: huggingface/modelscope/local/oss（历史兼容 upload/import/labelstudio）';

-- 最近一次导入任务的 source / repo_id
CREATE TEMP TABLE _ds_latest_import AS
SELECT DISTINCT ON (dataset_id) dataset_id, source, repo_id
FROM dataset_import_task
WHERE deleted = 0
ORDER BY dataset_id, created_at DESC;

-- 回填 origin（仅历史值）
UPDATE dataset d
SET origin = CASE it.source
               WHEN 'hf' THEN 'huggingface'
               WHEN 'modelscope' THEN 'modelscope'
               ELSE d.origin
             END
FROM _ds_latest_import it
WHERE d.id = it.dataset_id
  AND (d.origin IS NULL OR d.origin IN ('upload', 'import', 'labelstudio'))
  AND it.source IN ('hf', 'modelscope');

-- 回填 source_repo_id
UPDATE dataset d
SET source_repo_id = it.repo_id
FROM _ds_latest_import it
WHERE d.id = it.dataset_id
  AND d.source_repo_id IS NULL
  AND it.repo_id IS NOT NULL;

DROP TABLE _ds_latest_import;
