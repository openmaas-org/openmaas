[English](./README.en.md) | [简体中文](./README.md)

# E2E Smoke Tests (Playwright-core)

End-to-end smoke scripts for the training creation wizard and related APIs (no third-party UI/test framework introduced; only `playwright-core`).

## Dependencies
```bash
cd e2e
npm install                 # 安装 playwright-core
# 需要本地 chromium：任选其一
npx playwright install chromium
# 或复用已有：export CHROME_PATH=/path/to/chrome
# 或指定浏览器根：export PLAYWRIGHT_BROWSERS_PATH=~/.cache/ms-playwright
```

## Strictly Prohibited

**Do not overlay `docker-compose.e2e.yml` on the daily maas-m0 project.**
That overlay overwrites the PostgreSQL/MinIO/Nacos/Redis data volumes. E2E must use an independent project name and independent environment:

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

## Prerequisites (Environment Under Test)
- Web (Vite dev): `WEB_URL`, default `http://localhost:5173`
- Gateway API: `API_URL`, default `http://localhost:18080`
- Admin account: `MAAS_USER` / `MAAS_PASS`, default `admin/admin`

## Running
```bash
node run.mjs                     # 全部
node run.mjs p2-draft p12-p3     # 指定（不带 .mjs）
```

## Internationalization E2E (tests/i18n.mjs)

Verifies: API localization by `Accept-Language`, menu/model playground/notification copy, CJK leak scan (representative languages).

```bash
cd e2e
MAAS_PASS=<admin 密码> node tests/i18n.mjs
# 可选：
# I18N_E2E_DB=0          跳过通知 DB fixture（不测铃铛通知）
# I18N_E2E_OUT=<path>    指定报告路径（默认 docs/test-reports/i18n-e2e-<date>.json）
# MAAS_USER=admin API_URL=http://localhost:18080 WEB_URL=http://localhost:5173
```

CI: `.github/workflows/i18n-e2e.yml` (manually triggered, requires Secret `MAAS_PASS` and an accessible stack).

## Performance Baseline (perf/, not recommended for every smoke run)

```bash
MAAS_ADMIN_TOKEN=<token> PERF_SAMPLES=20 PERF_TTS_SAMPLES=5 PERF_WARMUP=2 \
PERF_OUT=docs/test-reports/chat-p95-2026-10-29.json \
node perf/chat-p95.mjs
```

## Script List (tests/)
| Script | Coverage |
|---|---|
| `p2-node` | Node options/accelerators/run plan/adaptation hints/summary |
| `p2-edit` | Editing: prefill, state locking, diff save and persistence |
| `p2-draft` | Server-side drafts: save/restore/discard, clear on submit, read-only view/copy |
| `p3-data` | Data step: filtering, subset selection, `trainSubsetId` persisted after submit |
| `p4-ui` | Interaction: navigation, retry adjacent default 10, node prerequisites, platform/vendor, precision, summary |
| `p5-ui` | Cancel/save draft, node details, base image hint adjacency |
| `p6-draft` | Server-side draft cross-device restore/discard clear |
| `p7-runtime` | Runtime image candidates/reachability, build entry, summary row |
| `p8-build` | Build submission and progress panel |
| `p9-output` | Job output: expected output preview |
| `p10-p1` | Option fixes: model/dataset format source, unlabeled |
| `p11-p2` | Model step: filtering, labels, variant descriptions, size slider |
| `p12-p3` | Task type two-level classification (optgroup + category filter) |
| `p13-p4` | Sampling scope train/val/test + lineage (configJson) |
| `p15-range` | Range slider (single track, dual handles, shows current value) |
| `p16-slider2` | Slider enhancements: ticks/keyboard/reset |
| `p19` | Data preparation grouped by set (dataset + sampling same color block) |
| `p20` | Sampling materialization master switch + three-set sub-switches |
| `p21` | Sampling/materialization style and semantics (font size/semantic color/icons) |
| `p22-ratio` | Sampling ratio ÷10/×10 and estimated sample count, materialization descriptions/bubbles |
| `p23-reorg` | Step reorganization (container image step), orchestration moved into precision/checkpoints, resource order and linkage |
| `p24-validate` | Validation dialog: streaming shallow/deep validation, re-validation, copy, close |
| `training-detail-ui` | Training detail: sticky summary, anchors, keyboard paging, checkpoint file modal |
| `training-metrics-chart` | Metrics chart: loss/lr dual axis, EMA toggle, tooltip, latest value+trend, >2k downsampling |
| `training-artifact-files` | Artifact card: files/folders, path row, name left-aligned, time/size, file preview dialog |
| `app-startup-resilience` | First screen: timeout fallback when login validation API hangs, no infinite spinner |
| `training-control-gating` | Training control: show/hide buttons by recipe capability, pause method selection, no-capability hint |
| `trainer-control-matrix` | Control matrix: all 30 recipe capability fields complete, no gaps in training classes, L3/custom validation |
| `training-list-control-gating` | Training list: row actions and batch actions filtered by recipe control capabilities |
| `training-checkpoint-state-ui` | Checkpoint state: full/weights-only, size summary, storage alert, saveOptimizer toggle |
| `compress-canvas-p1` | Compression canvas: condition edges/failure branches, layout restore, REGISTER/GATE forms, template instantiation, validate-and-run entry; supports `MAAS_ADMIN_TOKEN` |
| `artifact-governance-p0a` | Artifact governance panel, quick evaluation deep link, complete model card entry |
| `artifact-publication` | Public channel hints, public card draft, version diff/rollback, public precheck, submit approval, HF export, publication and audit |
| `compress-plan-p0` | Compression plan action matrix, wizard→canvas, quick compression→wizard one-way upgrade |
| `compress-plans-list` | Plan list quick view, archive/restore, batch delete drafts, notification bell |
| `storage-governance` | Storage dashboard, orphan prefix scan, cleanup candidate dry-run, cleanup request cancel |
| `navigation-ia` | Menu group order, single GPU governance entry, legacy GPU route redirect |
| `compress-plans-list` | Plan list quick view, archive/restore, batch delete drafts, notification bell |
| `storage-governance` | Storage dashboard, orphan prefix scan, cleanup candidate dry-run, cleanup request cancel |
| `navigation-ia` | Menu group order, single GPU governance entry, legacy GPU route redirect |
| `compress-logs-compare` | Step log dialog, compression task multi-select comparison and comparability hints |
| `compress-template-p2` | Template history/comparison/rollback, no horizontal overflow on mobile |
| `inference-ui` | Inference UI: detail tabs/deep links, statistics, version history, mobile cards, true streaming chat, Markdown, export, clear |
| `chat-isolation` | Yuanjing tenant+user isolation: session/message/SSE/real-human peer/private TTS privilege escalation; requires `MAAS_ADMIN_TOKEN` or an available admin account |
| `chat-isolation-ui` | Yuanjing UI-level user isolation: A's bot sessions visible only to A; A-B real-human sessions visible only to both parties |
| `perf/compress-canvas-dag` | Compression canvas large DAG baseline: `DAG_NODES` (default 50) first screen/full render/drag duration |
| `perf/chat-p95` | Yuanjing text/TTS p95 baseline; not run in default smoke; supports `PERF_SAMPLES`, `PERF_TTS_SAMPLES`, `PERF_WARMUP`, `PERF_OUT` |
| `perf/chat-media-p95` | chat-specific ASR / image p95 sampling; supports `ASR_SAMPLES`, `IMAGE_SAMPLES`, `PERF_OUT`; images require sufficient GPU memory |
