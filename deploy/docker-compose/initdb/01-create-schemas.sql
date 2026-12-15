-- 单库多 schema：所有服务合并到同一个数据库 maas，按 schema 隔离各自数据。
-- 仅在数据卷为空（首次初始化）时执行；默认库为 POSTGRES_DB=maas。
-- schema 名使用服务缩写，不加 maas_ 前缀；账号（POSTGRES_USER）创建即拥有，无需额外授权。
CREATE SCHEMA IF NOT EXISTS base_model;   -- base-model-service
CREATE SCHEMA IF NOT EXISTS dataset;      -- dataset-service
CREATE SCHEMA IF NOT EXISTS training;     -- training-orchestration
CREATE SCHEMA IF NOT EXISTS artifact;     -- artifact-service
CREATE SCHEMA IF NOT EXISTS serving;      -- serving-service
CREATE SCHEMA IF NOT EXISTS eval;         -- eval-service
CREATE SCHEMA IF NOT EXISTS compress;     -- compress-service
CREATE SCHEMA IF NOT EXISTS gpu;          -- scheduler-service（GPU 资源）
CREATE SCHEMA IF NOT EXISTS assistant;     -- assistant-service（智伴在线助手）
CREATE SCHEMA IF NOT EXISTS admin;         -- admin-service（平台管理面）
