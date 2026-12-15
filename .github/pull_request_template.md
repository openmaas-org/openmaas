## 变更说明

<!-- 做了什么、为什么；关联 Issue/ADR/需求 -->

## 检查清单

- [ ] 遵循项目文档规范（`AGENTS.md` / `docs/coding-guideline.md` / `docs/test-guideline.md`）
- [ ] 分层依赖 `adapter → app → domain ← infrastructure` 未被破坏（ArchUnit）
- [ ] 中文注释齐备；数据库字段 `COMMENT ON` 已落库
- [ ] **对话框规范**：绑定实体的对话框**先清空再按实体填充**、**禁用表单草稿**（或草稿 key 绑定实体 id）；`npm run lint:drafts` 通过（规则见 coding-guideline 第六章）
- [ ] 任务生命周期改动遵循 ADR-0013（终态 `succeeded/cancelled/abandoned`；`failed` 非终态可重试），并更新 `docs/protocol/task-lifecycle-shared-kernel.md` 落地清单
- [ ] 前端：`typecheck` / `i18n:audit`（18 语种）/ `build` 通过
- [ ] 后端：相关模块 `mvn -o test` 通过
- [ ] Python：相关 runtime `pytest` 通过
- [ ] 数据库迁移已提供且可回滚（`deploy`/`db/migration`）
- [ ] 部署变量变更已同步 `docs/ref/deploy-env.md`
- [ ] 无密钥/凭据入库或入日志

## 测试证据

<!-- 命令与结果、关键日志、截图/e2e 输出 -->
