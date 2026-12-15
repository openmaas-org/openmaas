# maas-translation-service

轻量多语种翻译组件（Phase 1）。

## API

```text
POST /api/v1/translation/translate
POST /api/v1/translation/detect
POST /api/v1/translation/feedback
GET  /api/v1/translation/glossaries
GET  /api/v1/translation/languages
GET  /healthz/live
GET  /healthz/ready
GET  /metrics
```

独立 worker（可选）：

```text
POST /api/v1/translation-worker/translate   # 仅供 translation-service 调用
GET  /healthz/live
GET  /healthz/ready
```

设置 `TRANSLATION_WORKER_URL` 后，`translation-service` 只把 Argos/OPUS/M2M100
交给 `translation-worker`；LLM 由 `translation-service` 直连专用
`translation-llm-worker`，不再经过 translation-worker。
`translation-worker` 使用同一镜像，命令 `python -m translation_service.worker`，
并拒绝 `engine=llm`。

请求：

```json
{
  "text": "Hello world",
  "sourceLang": "en",
  "targetLang": "zh-CN",
  "mode": "standard",
  "allowFallback": false,
  "allowPivot": true,
  "glossary": "all"
}
```

`allowPivot=true` 时，无直连方向自动经英语中转；设为 `false` 只允许直连。
`GET /api/v1/translation/glossaries` 返回可选术语表 profile；翻译请求的
`glossary` 选择 profile（默认取术语表文件的 `default`）。

`POST /api/v1/translation/detect` 用轻量脚本/词表检测源语言，返回
`language`、`confidence`、`reliable`、`method`；低置信度不自动切换语言。

`POST /api/v1/translation/feedback` 记录译文质量反馈，写入
`TRANSLATION_FEEDBACK_PATH`（默认 `/models/translation/feedback.jsonl`）。
反馈只保存方向、路线、引擎、问题类型和可选说明，不接收原文/译文。
`GET /api/v1/translation/languages` 的每个 target 会返回 `route`（`direct`/`pivot`）、
`via`（中转语言，直连为 `null`）和质量状态；前端据此展示“直连/经英语中转”。

## 语言 Pilot（2026-10-28）

当前支持 48 种语言；新增 pilot / Batch 2A / Batch 2B / C2 / C1：

```text
it 意大利语  nl 荷兰语  pl 波兰语
tr 土耳其语  vi 越南语  fa 波斯语
id 印尼语    ms 马来语  cs 捷克语
sv 瑞典语    da 丹麦语  nb 挪威语
uk 乌克兰语  hi 印地语  he 希伯来语
th 泰语      el 希腊语  bg 保加利亚语
```

Argos 包覆盖 `en↔语言`；新方向先 `degraded`，质量验收前不提升。
Batch 2B 涉及 RTL、Devanagari、Thai、Greek、乌克兰/保加利亚西里尔区分；C2 角色语言及 C1 的 `bn/ca/fi/hu/ro/sk/sl/sq/ur/ne/mr/te/ku/lb/sr` 通过 LLM 方向接入，质量待验收。

- Argos 包需安装到模型卷 `.local/share/argos-translate/packages/`；
- 新增方向先使用 `degraded`，完成业务样本验收后再提升；
- MiniSBD 缺少对应语言模型时自动回退英文 SBD，避免离线首次请求卡住；
- 自动源语言检测已覆盖六种 pilot 语言；波斯语与阿拉伯语按文字特征区分。

## 模型卷

容器约定：

```text
/models/translation/
  manifest.json
  .local/share/argos-translate/packages/
  .local/share/argos-translate/minisbd/
```

说明：

- `HOME=/models/translation`；
- Argos 包与 MiniSBD 缓存都落在模型卷；
- manifest 控制方向、模式（`fast/standard/high`）、引擎、许可证和 `enabled/degraded/disabled`；
- 模型卷需要可写，因为 MiniSBD 会生成/缓存分词模型；
- 不建议把模型打进镜像。

Compose 使用：

```bash
TRANSLATION_MODEL_DIR=/mnt/maas_data/translation \
docker compose --profile translation up -d translation-service
```

Helm：

```yaml
appPlane:
  translation:
    enabled: true
    modelHostPath: /mnt/maas_data/translation
```

启用前先准备：

1. `manifest.json`；
2. Argos 模型包；
3. 许可证核查结果；
4. 业务语料验收结果。

默认不启用翻译应用，未验证方向不应进入生产。

## LLM-MT

`en↔zh-CN` 等方向由专用 `translation-llm-worker` 处理，manifest 中 `engine=llm`。
需要注入：

```text
TRANSLATION_LLM_BASE_URL=http://translation-llm-worker:8000/v1
TRANSLATION_LLM_API_KEY=<key>
```

`translation-llm-worker` 复用 inference-worker 的本地 SSD 模型文件缓存，
但保持独立端点和显存生命周期；1.8B 空闲 300s、7B 空闲 120s，
显存预算分别 12288/24576 MiB，加载前按 GPU 总量换算 vLLM 比例。
冷启动由请求触发，超时/失败由 service 回退 M2M100/Argos。

LLM 方向会按字符预算合并句子，保留上下文；不把 API Key 写入 manifest。

模式说明：

```text
fast      低延迟；CPU 或小模型；未通过质量门禁的方向不可用
standard  默认；平衡质量与延迟
high      质量优先；高质量 profile/专用资源；默认不静默降级
```

响应会返回：

```text
route / via / modeRequested / modeEffective / fallbackUsed / engine / qualityStatus
```

默认 `allowFallback=false`；只有显式允许时才按 `high -> standard -> fast`
降级，并在响应中标记实际模式。

## 术语表、许可证与语料

- 术语表：`/models/translation/glossary.json`，支持旧版扁平
  `source->target` 或新版 `profiles`（全部/通用/商务/文化遗产/汽车/舞蹈/韩国文化）；
  示例见 `config/glossary.profiles.example.json`。
- 许可证门禁：`TRANSLATION_REQUIRE_COMMERCIAL=true` 时排除
  `commercial=false` 的方向；`TRANSLATION_ALLOW_DEGRADED=false` 时排除
  `degraded` 方向。
- 业务语料模板：`eval/corpus.example.jsonl`；真实业务语料应放部署侧私有目录，
  不提交仓库。每方向建议 100–300 条，并分别验收 Fast/Standard/High。

## OPUS 说明

当前镜像同时安装 Argos 与 OPUS 依赖：

```text
transformers==5.20.2
torch==2.10.0
sentencepiece==0.2.2
```

OPUS 模型使用模型卷：

```text
/models/translation/models/opus/<source>-<target>/
```

`OpusMtEngine` 使用 `local_files_only=true`，不会在运行期访问 HuggingFace。
manifest 中 OPUS 方向需填写 `model_path`；未准备模型的方向不要启用。
