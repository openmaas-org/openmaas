[English](./README.md) | [简体中文](./README.zh-CN.md)

# docs/ Navigation

> This directory is the single source of truth for OpenMaas engineering documentation, published one-way to the `ai-maas-docs` documentation site; the documentation site does not write back. For the global documentation index and reading guidelines, see `AGENTS.md` in the repository root.

![OpenMaas Capability Map](./public-assets/readme/openmaas-capability-map.en.svg)

## First Deployment Entry

- [00 Environment Prerequisites](ref/deployment-faq/00-prerequisites.en.md) — Git, Docker / Compose installation, and preflight checks
- [Quickstart](../QUICKSTART.md) — shortest start steps and entry points
- [Deployment FAQ](ref/deployment-faq/README.en.md) — common first-deployment issues and the [Error Message Index](ref/deployment-faq/README.en.md#error-message-index)
- [Deployment Environment Variables](ref/deploy-env.md) — `.env`, registries, timezone, and security settings
- Quick links: [Environment Prerequisites](ref/deployment-faq/00-prerequisites.en.md) · [Environment and Installation](ref/deployment-faq/01-environment.en.md) · [Network and Registries](ref/deployment-faq/02-network-registry.en.md) · [Configuration and Startup](ref/deployment-faq/04-config-startup.en.md) · [Runtime and Recovery](ref/deployment-faq/07-runtime-recovery.en.md)

## Directory Purposes

| Directory | Purpose |
|---|---|
| `docs/` (root) | **Core**: required/authoritative guidelines and indexes (see table below), plus build configuration `checkstyle.xml` |
| `docs/plan/` | **Planning**: phased implementation plans, backlog, roadmap (grouped by topic into subdirectories) |
| `docs/design/` | **Design**: detailed feature/module designs, technology selection assessments (under review) |
| `docs/ref/` | **Reference**: guides, manuals, environment/deployment instructions, troubleshooting |
| `docs/user-guide/` | **User Guide**: task-oriented, multi-page manual for business users, ML engineers, and tenant operators (full text and screenshots are published to the documentation site, not the public source repository) |
| `docs/admin-guide/` | **Admin Guide**: governance and operations manual for platform and tenant administrators (full text and screenshots are published to the documentation site, not the public source repository) |
| `docs/adr/` | Architecture Decision Records (ADR) |
| `docs/protocol/` | **Protocol contracts** for runtime/gateway, etc. (schemas, state machines, message formats) |
| `docs/poc/` | Proof-of-concept records (conclusions may not be adopted) |
| `docs/test-reports/` | Test/regression reports |
| `docs/public-assets/` | **Public assets**: public images and diagrams for README/docs site (included in public releases) |
| `docs/images/` | **Internal assets**: internal documentation screenshots and images (not included in public releases) |
| `docs/icons/` | Icon asset inventory, usage guidelines, and page-by-page cross-reference (development reconciliation) |

## Root Core Documents

- `coding-guideline.md` — Coding guidelines (must follow)
- `test-guideline.md` — Testing guidelines (must follow)
- `codebase-detail.md` — Source code index (should be updated and synchronized at all times)
- `naming-convention.md` — Service and runtime naming convention (single source of truth)
- `DB_SCHEMA_PLAN.md` — Database and domain models

## Documentation Bilingualism

- `docs-i18n-policy.md` — Public documentation bilingual policy, priorities, naming, and release requirements
- `i18n-manifest.json` — Bilingual documentation inventory and translation status (P0/P1)

## Common Entry Points

- Architecture: [ARCHITECTURE.en.md](../ARCHITECTURE.md) — deployment/runtime topology, layers, and data planes
- User Guide: documentation site [English](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.en.md) / [Chinese](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.md)
- Admin Guide: documentation site [English](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.en.md) / [Chinese](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.md)
- Deployment FAQ: `ref/deployment-faq/README.md`
- Platform troubleshooting: `ref/troubleshooting.md`
- Deployment environment variables: `ref/deploy-env.md`
- Multi-architecture image build: `ref/multi-arch-build.md`

## Planning Subdirectories

- `plan/backlog.md` — To-do list / gap analysis
- `plan/base-model/` — Base model related planning (closeout, scan UI, detail tabs, variant cards, health/progress, etc.)
- `plan/dataset/` — Dataset related planning (closeout, detail tabs, etc.)
- `plan/scan/` — Scanning related planning (details, fault tolerance, robustness, duration, manual dialogs, etc.)
- `plan/platform/` — Platform-level planning (runtime, naming, node orchestration, tenant/admin console, assistant, open-source release, etc.)
- `plan/ui/` — Frontend/interaction planning (overall UX, quotas, training lifecycle, etc.)
- `plan/training/` — Training execution model and runtime images (problem ①② solutions)

## Notes

- This documentation directory was reorganized on 2026-10-09: core guidelines remain in the `docs/` root, and the rest is categorized by plan/design/ref; see `reorg-plan.md` for details.
- New documents should be placed in the corresponding subdirectory; changes to core guidelines should be synchronized with the `AGENTS.md` documentation index.
