# i18n 术语表

> 用于多语言文案的一致性约束。新增语言包时，以下术语保持一致，不逐语言重新发明概念。

## datasetPurpose

| key | 中文 | English |
|---|---|---|
| `training` | 训练 | Training |
| `calibration` | 校准 | Calibration |
| `golden` | 金标 | Golden set |
| `fidelity` | 保真评测 | Fidelity evaluation |
| `knowledge` | 知识库 | Knowledge base |
| `source` | 源数据 | Source data |
| `regression` | 回归 | Regression |
| `safety` | 安全 | Safety |
| `testFixture` | 测试夹具 | Test fixture |

## releaseStatus

| key | 中文 | English |
|---|---|---|
| `draft` | 草稿 | Draft |
| `published` | 已发布 | Published |
| `withdrawn` | 已撤回 | Withdrawn |

## scanDisposition

| key | 中文 | English |
|---|---|---|
| `allow` | 允许 | Allow |
| `warn` | 警告 | Warn |
| `block` | 阻断 | Block |

## datasetDetail

| key | 中文 | English |
|---|---|---|
| `displayName` | 显示名称 | Display name |
| `name` | 数据集名称 | Dataset name |
| `format` | 文件格式 | File format |
| `license` | 许可证 | License |
| `licenseUndeclared` | 未声明 | Not declared |
| `tags` | 标签 | Tags |

## 维护规则

1. `zh-CN.json` 与 `en-US.json` 是完整基准，二者 key 集合必须完全一致。
2. `en-US.json` 同时是运行时回退语言：其他语种缺失的 key 自动显示英文。
3. 其他语种允许只覆盖部分 key（子集），但不得包含基准之外的 key。
4. 修改术语时同步更新本表。
5. CI 执行 `npm run i18n:audit`（中英一致 + 其他语种子集）与 `npm run i18n:inline`
   （源码内联 `tt()/t()/L()` 的 key 必须已入库）；任一失败即阻断。
6. 新增文案优先写入语言包，避免在内联 `tt('key','中文回退')` 中留下未入库 key。
