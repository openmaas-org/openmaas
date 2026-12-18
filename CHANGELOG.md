# Changelog

All notable changes to OpenMaas are documented here.

The format follows Keep a Changelog and the project uses semantic versioning.

## [Unreleased]

## [0.2.1] - 2026-12-18

### Added

- OpenAI-compatible inference entry with tenant API keys, model aliases, and `/v1/models` / `/v1/chat/completions`.
- OpenAI access management UI in the web console.
- Bilingual User Guide and Admin Guide with Chinese and English screenshots.
- Bilingual root and deployment documentation, including capability map, lifecycle, and deployment topology diagrams.
- Quickstart environment preflight, first-deployment prerequisites, and LAN access guidance.
- Default Quickstart CPU `linux/amd64` prebuilt images published to `ghcr.io/openmaas-org/maas/*:0.2.1`.
- Third-party component license notices.

### Changed

- Product footer attribution now uses `OpenMaas Contributors`.
- Public release defaults and displayed version updated to `v0.2.1`.

### Fixed

- Public URL resolution, browser-facing MinIO previews, and dual-instance isolation.
- Helm availability handling in deployment environment checks.

## [0.2.0] - 2026-12-15

### Added

- Self-hosted base model, dataset, training, artifact, inference, evaluation, compression, image and resource governance modules.
- Training-to-inference pipeline with preflight snapshots, stage state machine, leases, recovery, cost attribution, templates and triggers.
- CPU Quickstart with source build, MinIO pinning, image mirror options and offline import guidance.
- Multi-tenant login reservation with tenant code and tenant domain resolution.
- Deployment FAQ and troubleshooting documentation.
- i18n audit gate across all supported locales.
- ModelScope support enabled by default in the `model-puller` image.

### Changed

- Project branding and documentation updated for OpenMaas.
- License changed to Apache-2.0; source headers and package metadata aligned.
- Quickstart no longer depends on internal registry or fixed intranet addresses.

### Fixed

- Self-service password change now uses the authenticated username instead of numeric user ID.
- Serving health no longer becomes DOWN when SMTP is not configured.
- MinIO and image-service source resolution no longer assume unavailable upstream access.
- Single-host Quickstart workers advertise container-network endpoints and ports correctly.
- Ollama worker selects a preferred GGUF variant from multi-variant model directories.
- MinIO presigning uses an explicit region so browser-facing URLs can be generated without container-side public endpoint access.
- Dataset preview falls back to the dataset's actual CSV/JSONL object when the legacy `data/train.csv` layout is absent.
- Feature verification waits for started services before running API checks.

## [0.1.0] - 2026-09-25

Initial internal skeleton. Not a public release.
