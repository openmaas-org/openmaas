-- 压缩方案模板：BUILTIN 全租户只读；TENANT 按租户隔离。
CREATE TABLE IF NOT EXISTS compression_plan_template (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  scope VARCHAR(16) NOT NULL DEFAULT 'TENANT',
  code VARCHAR(64) NOT NULL,
  name VARCHAR(128) NOT NULL,
  description TEXT,
  status VARCHAR(16) NOT NULL DEFAULT 'draft',
  current_version INT NOT NULL DEFAULT 1,
  created_by BIGINT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at TIMESTAMPTZ,
  archived_at TIMESTAMPTZ
);
COMMENT ON TABLE compression_plan_template IS '压缩方案模板';
COMMENT ON COLUMN compression_plan_template.scope IS 'BUILTIN/TENANT';
COMMENT ON COLUMN compression_plan_template.status IS 'draft/published/archived';
CREATE UNIQUE INDEX IF NOT EXISTS uq_plan_template_code
  ON compression_plan_template (scope, tenant_id, code);

CREATE TABLE IF NOT EXISTS compression_plan_template_version (
  id BIGINT PRIMARY KEY,
  template_id BIGINT NOT NULL,
  version INT NOT NULL,
  definition_json JSONB NOT NULL,
  input_schema_json JSONB,
  created_by BIGINT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE compression_plan_template_version IS '压缩方案模板不可变版本';
CREATE UNIQUE INDEX IF NOT EXISTS uq_plan_template_version
  ON compression_plan_template_version (template_id, version);

INSERT INTO compression_plan_template
  (id, tenant_id, scope, code, name, description, status, current_version, published_at)
VALUES
  (2117800000000000001, 0, 'BUILTIN', 'builtin-prune-awq', '剪枝 + AWQ',
   'SparseGPT 2:4 → AWQ W4A16', 'published', 1, now()),
  (2117800000000000002, 0, 'BUILTIN', 'builtin-gguf', 'GGUF Q4_K_M',
   'HF safetensors → GGUF Q4_K_M', 'published', 1, now())
ON CONFLICT (id) DO NOTHING;

INSERT INTO compression_plan_template_version
  (id, template_id, version, definition_json, input_schema_json)
VALUES
  (2117800000000000003, 2117800000000000001, 1,
   '{"steps":[{"stepKey":"prune","stepType":"TRANSFORM","subtype":"prune","displayName":"SparseGPT 2:4","params":{"maskStructure":"2:4","sparsityRatio":0.5,"maxAttempts":1}},{"stepKey":"awq","stepType":"TRANSFORM","subtype":"awq","displayName":"AWQ W4A16","params":{"maxAttempts":1}}],"edges":[{"fromStepKey":"prune","toStepKey":"awq","condition":"always"}]}',
   '{"source":true,"calibration":true}'),
  (2117800000000000004, 2117800000000000002, 1,
   '{"steps":[{"stepKey":"gguf","stepType":"TRANSFORM","subtype":"gguf","displayName":"GGUF Q4_K_M","params":{"maxAttempts":1}}],"edges":[]}',
   '{"source":true,"calibration":false}')
ON CONFLICT (id) DO NOTHING;
