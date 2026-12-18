[English](./troubleshooting.en.md) | [简体中文](./troubleshooting.md)

# Troubleshooting

> Common issues summary: symptom → root cause → resolution → prevention. When adding a new issue, append it using this template.
> For user-facing deployment issues, see [Deployment FAQ](deployment-faq/README.en.md) first.

## 0. Strictly forbidden: loading `docker-compose.e2e.yml` in the daily stack

**Symptom**

- After `maas-postgres` is recreated, service logs are flooded with `relation "xxx" does not exist`.
- Multiple frontend menus show "failed to load data".
- The database still has the schema, but business tables are missing or empty.

**Root cause**

`docker-compose.e2e.yml` overrides PostgreSQL/MinIO/Nacos/Redis from the daily bind directories to E2E named volumes. When the daily project is combined with this overlay, it mounts empty E2E data volumes.

**Strictly forbidden**

```bash
# 严禁在日常/开发/演示环境执行
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

Only use the following for daily startup:

```bash
cd deploy/docker-compose
docker compose up -d --build
```

E2E must use an independent project name and run in a dedicated test environment:

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

**Recovery**

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml up -d --no-deps --force-recreate postgres
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

See `docs/records/incidents/2026-11-05-postgres-e2e-overlay.md` for the full record.


## 1.1 Gateway 500 / frontend "network error" after service recreation

**Symptom**

- After recreating containers such as dataset-service / model-service, frontend requests report "network error, please check connection", and gateway logs show:
  ```text
  Connection refused: /172.24.0.x:8082
  ```
- Accessing the new container directly works, but requests through the gateway still hit the old container IP.

**Root cause**

After local Compose recreates a container, its IP changes. The old Nacos instance is not promptly removed from the gateway load-balancer list, so the gateway keeps routing to the destroyed old container.

**Resolution**

```bash
cd deploy/docker-compose
docker compose up -d --no-deps --force-recreate maas-gateway
```

Wait until the gateway is healthy, then retry. In production, verify the registry deregisters old instances and the gateway refresh policy.

**Prevention**

- If requests through the gateway return 500 after recreating a business service, first check whether the target IP in gateway logs belongs to the old container.
- Avoid recreating multiple services strongly depended on by the gateway at the same time during release/restart windows.

## 1.2 Container does not restart automatically after OOM

**Symptom**

- Service logs show `Terminating due to java.lang.OutOfMemoryError: Java heap space`.
- After exiting, the container remains stopped and requires manual `docker compose up`.

**Root cause**

- The container has no `restart` policy configured (Docker defaults to `no`).
- The JVM is configured with `-XX:+ExitOnOutOfMemoryError`, so the process exits immediately on OOM.

**Resolution**

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' maas-image-service
cd deploy/docker-compose
docker compose up -d --no-deps image-service
```

**Fix**

- All management-plane services/infrastructure uniformly use `restart: unless-stopped`.
- image-service uses a 60% heap and enables `HeapDumpOnOutOfMemoryError`.
- Heap dump directory: `deploy/docker-compose/docker_data/heapdumps/`.
- model-compressor adds sourceBytes host/cgroup pre-checks, low-memory loading, and `MEMORY_INSUFFICIENT`; 14B AWQ no longer waits until 76% loaded before being killed by `-9`.
- See `docs/plan/platform/container-runtime-resilience.md` for details.

**Inspection**

```bash
bash deploy/scripts/check-container-oom.sh
bash deploy/scripts/check-container-oom.sh --fail-on-oom
```

Prometheus alerts: `MaasContainerOOMKilled`, `MaasContainerRestartStorm`.

## 2. Node shows offline, agent repeatedly gets "HTTP 429" (gateway rate limiting)

**Symptom**
- A compute node shows "offline" for a long time; `docker logs -f maas-node-agent` continuously outputs:
  ```
  WARNING maas_runtime.connector connection lost: server rejected WebSocket connection: HTTP 429; reconnecting in 30.0s
  ```
- Repeatedly running one-click onboarding still fails to bring it online; gateway logs show `[GATEWAY RESPONSE] ... /ws/node-agent status=429`.

**Root cause**
- Gateway rate limiting (`GATEWAY_RATELIMIT_ENABLED=true`) uses a Redis fixed-window counter, but the old implementation only set `EXPIRE` when the count was 1. Once a rate-limit key has **no TTL**, the count **accumulates forever**, and after exceeding `burst-capacity` the IP + path **continuously gets 429**.
- Also, `/ws/**` (WebSocket handshake) was included in rate limiting; node reconnection is normal behavior and should not be blocked by API rate limiting.
- Diagnostic commands:
  ```bash
  docker exec maas-redis redis-cli --scan --pattern 'maas:rl:*'
  # 典型异常：ttl=-1（永不过期）、count 很大
  docker exec maas-redis redis-cli ttl 'maas:rl:192.0.2.161:/ws/node-agent'
  ```

**Resolution (emergency)**
```bash
deploy/scripts/clear-ratelimit.sh            # 清空 maas:rl:*
deploy/scripts/clear-ratelimit.sh --dry-run  # 仅查看待删键
```
After cleanup, the node reconnects and comes online within about 30s.

**Fix (code, built in)**
- Rate-limit keys are changed to **time-window buckets** (`maas:rl:{client}:{path}:{bucket}`) with guaranteed `EXPIRE`; when the window rolls over, a new key is used, eliminating accumulation without TTL.
- By default, `/ws/`, `/actuator`, and `/internal` are **excluded** (overridable via `GATEWAY_RATELIMIT_EXCLUDE_PATHS`).
- Unit tests: `RateLimitGlobalFilterTest` (exclusions and window-bucket keys).

**Prevention**
- After upgrading the gateway, confirm `GATEWAY_RATELIMIT_EXCLUDE_PATHS` contains `/ws/`.
- Monitor the number and TTL of `maas:rl:*` keys; alert on keys with `ttl=-1`.

**Design principles (long-term, must be followed)**
- **API rate limiting only covers REST business APIs** (`/api/v1/**`); **long-lived connections (`/ws/**`), health checks (`/actuator/**`), and internal APIs (`/internal/**`) are not rate-limited** (excluded by default, see `GATEWAY_RATELIMIT_EXCLUDE_PATHS`).
- Rate-limit keys **must have a TTL** (using time-window buckets `...:{bucket}`); counters without expiration are forbidden.
- See core principle #10 in `docs/coding-guideline.md`.

## 2. `localhost` connection refused inside component containers / component environment not injected

**Symptom**
- image-builder logs: after `[IMAGE INSPECTOR] start ... service=http://localhost:18092`, it continuously logs `poll failed: Connection refused`; pulling base images from the frontend fails.
- Other runtimes (model-puller/trainer/server/compressor/dataset-importer/inference-worker) fail to connect to the control plane/MinIO.

**Root cause**
- Components run in **containers on the node**, where `localhost` points to the container itself; runtime defaults are mostly `localhost:*` (e.g., `MAAS_IMAGE_URL=http://localhost:18092`, `MAAS_HUB_URL=ws://localhost:808x/...`, `MAAS_MINIO_ENDPOINT=localhost:9000`).
- When the control plane deploys components, it **did not inject** these environment variables → they fell back to localhost defaults.

**Resolution (code, built in)**
- When deploying/recreating components, the control plane's `ComponentEnvResolver` **auto-injects by role** (user-specified env takes precedence):
  - Common: `MAAS_NODE_ID/TENANT_ID`, `MAAS_BOOTSTRAP_TOKEN`/`MAAS_INTERNAL_TOKEN`, `MAAS_MINIO_ENDPOINT(=<host>:19000)/ACCESS_KEY/SECRET_KEY/BUCKET`, `MAAS_HF_ENDPOINT`, `MAAS_MODELSCOPE_ENDPOINT`.
  - hub: `MAAS_HUB_URL=ws://<host>:18080/ws/{runtime|dataset|serving|compress}`.
  - image-builder: `MAAS_IMAGE_URL=http://<host>:18092`, `MAAS_REGISTRY_URL=<host>:15000`, `MAAS_BUILDER_NODE_ID`.
- Address derivation is consistent with management-plane fixed ports (gateway 18080 / image-service 18092 / MinIO 19000).
- Troubleshooting: component details "environment variables" should contain the above items; `exec printenv MAAS_IMAGE_URL` should point to the management-plane host rather than localhost.
- Also, the deployment dialog now **resets node selection** (avoiding components consistently landing on the same node).

**Prevention**
- New runtimes that use external addresses must inject them via `ComponentEnvResolver`; relying on localhost defaults is forbidden.

## 3. Base image pull fails: Docker manifest 415 / media-type conflict 400

**Symptom**
- Pulling a base image from the frontend fails with task errors:
  - `415 Unsupported Media Type ... mediaType: application/vnd.docker.distribution.manifest.v2+json`
  - `400 ... changing manifest media-type from "application/vnd.oci.image.index.v1+json" to "application/vnd.oci.image.manifest.v1+json" is disallowed`
- Some images (such as `postgres:16`) succeed, while Docker schema2 / manifest list images fail.

**Root cause**
- Localization directly passes through the upstream manifest's **Docker media type**; the local registry (zot) does not accept Docker schema2/manifest list (415), or conflicts with the media type of an **existing tag** (400, re-pulling an already mirrored image).
- When rebuilding the filter index, child `mediaType` values were not unified to OCI.

**Resolution (code, built in)**
- Localization uniformly normalizes to **OCI**: leaf manifests rewrite `mediaType` to OCI manifest and **recompute digest**; multi-platform manifests uniformly rebuild an **OCI index** (children use normalized digest/mediaType).
- Before pushing a tag, **delete the existing tag first** (overwrite on re-pull/update), resolving 400 conflicts.
- Scope: base image pulling and multi-arch pushing (same `RegistryTransfer`).
- Verified: `curlimages/curl`, `busybox:1.36` (re-pull), and `postgres:16` all succeed.

**Prevention**
- When adding registry transfers, keep "upstream media type → OCI normalization + tag overwrite" unchanged; for multi-arch, always rebuild the OCI index.

## 4. Image naming migration (old → new)

**Background**: After naming unification, old repository paths need migration (tags are immutable, so this is a **re-push**).

| Old | New |
|---|---|
| `maas/base/<name>:<tag>` | `public/base/<category>/<name>:<tag>` |
| `maas/base:<flavor>-latest` | `maas/flavor/<flavor>:latest` |
| `private/local/<name>:<tag>` | `private/<tenantId>/<name>:<tag>` |

**Tools**:
- **Server-side in-place migration (recommended)**: `POST /api/v1/images/base-images/{id}/relocate` or `POST /api/v1/images/base-images/relocate-all` (`{dryRun}`) — copies the old repository to the new path within this registry, **preserving digest without re-downloading from upstream**; you can also use `MAAS_TOKEN=... deploy/scripts/migrate-image-paths.sh --relocate-api [--dry-run]`.
- **Resumable session persistence**: Chunked upload sessions are written to `MAAS_IMAGE_UPLOAD_SESSION_DIR` (default `/app/uploads`, compose mounts `docker_data/image-upload`), so resume still works after container restarts; `UploadSessionCleaner` cleans expired sessions hourly according to `maas.image.upload.session-ttl-hours` (24), and also cleans leftovers when the target blob already exists.
- **Clean up old paths**: `relocate` supports `?pruneOld=true`, `relocate-all {pruneOld:true}`, and the script supports `--prune-old` (delete the old tag after successful migration).
- **Mount first**: `relocate`/layer copying tries cross-repository blob mount within the same registry first (zero-copy), falling back to stream copy on failure; migration/re-pull is faster.
- **skopeo migration**: `deploy/scripts/migrate-image-paths.sh --registry <host:port> [--tenant 0] [--dry-run] [--yes]` (enumerates registry repositories and copies; by default only prints the plan).
- Base image repository paths have been normalized by `V10__base_image_repo_naming.sql`, and `local_ref` aligned by `V11__base_image_local_ref_align.sql`; then use the tools above to copy the **actual images** to the new paths; on success, `relocate` refreshes `local_ref/local_available`.

**Verification**: After migration, components/engines/specs reference the new paths; strict `baseImage` validation only accepts `public/base/<category>/...` or `public/engine/...`.

## 5. After pausing a pull, "Resume/Pull" reports "upstream digest unchanged"

**Symptom**: After pausing a base image pull (e.g., `pytorch/pytorch:latest`) midway, clicking "Resume/Pull" in the list shows "upstream digest unchanged, use re-pull to force update"; however, clicking "Pull" on the detail page enqueues successfully.

**Root cause**: `pull-preview` only compares digests and returns `same` without checking `pullStatus`; the frontend list `onPull` blocks all `same` results (for paused state, the digest often still equals upstream, so it is mistakenly blocked). Backend `pull(force=false)` actually only skips when `pullStatus=mirrored`, so the paused state could resume. Also, `pause()` sets `cancelFlags`, but `enqueue`/`retry` never clear them, causing the "resume" to be immediately judged by the worker as "pull cancelled" and end in `cancelled`.

**Fix**:
- `PullPreview` adds `pullStatus`/`resumable` (true for paused/cancelled/failed); frontend `onPull` ignores `same` when `resumable` and resumes directly.
- `pull(force=false)` prefers reusing the most recent `paused` task for paused state (`retry`, preserving completed layers and attempt count), otherwise enqueues.
- Both `enqueue` and `retry` clear `cancelFlags`/`pauseFlags` to avoid resume being immediately cancelled.

**Verification**: `ImagePullServiceTest` (paused+same→reuse, mirrored+same→`-1`, preview.resumable, pause→resume→succeeded); `npm run e2e:images` asserts "resume after pause is not gated by digest".

## 6. Pull progress missing rate and remaining time

**Requirement**: Show real-time rate and ETA next to the progress bar.

**Implementation (frontend sampling)**: The `useProgressRate` composable samples `{done,ts}` per poll, smooths instantaneous rate with EWMA (default 0.4), `eta=remaining bytes/rate`; `formatRate`/`formatDuration` (from `useLocale`) format the output. The list progress column, base image detail page (with an added 1.5s poll), and pull queue dialog all show `12.3 MB/s · 剩余 1m20s`. State transitions (queued/paused/completed) reset sampling, and nothing is shown when samples are insufficient.

## 7. Large image pull fails: `416 Requested range not satisfiable`

**Symptom**: Large images (e.g., `ollama` 3.5GB) fail after downloading to ~99% with `416 Requested range not satisfiable` (earlier it was `Invalid HTTP method: PATCH`, fixed by `JdkClientHttpRequestFactory`).

**Root cause**: Blob upload uses "download to temp file → chunked PATCH PUSH to zot", with resumable sessions (`location/offset`) persisted in `MAAS_IMAGE_UPLOAD_SESSION_DIR`. When the previous session has already expired on the zot side (expired/container restart) or does not match the current repository, reusing the old `offset` to send `Content-Range` makes zot return 416.

**Final root cause**: The `Content-Range` of chunked PATCH was written in HTTP form `bytes <start>-<end>`; the OCI Distribution spec requires `<start>-<end>` (**without the `bytes ` prefix**), so zot returned 416.

**Fix**:
- Change `Content-Range` to the spec format `start-end`; chunk size 8MB→16MB.
- Resumable session key changed to `sha256(registry|repo|digest)` (`UploadSessionStore`), eliminating cross-repository/same-digest conflicts.
- Before PATCH, `GET` the upload URL to validate the server offset (`Range` header); if inconsistent, trust the server or restart from 0; on `416/404`, discard the session and retry once; clean up after success.
- On failure, retain the last progress (do not reset to zero).
- Verified: `ollama` (3.78GB) end-to-end `succeeded`; unit tests `HttpRegistryTransferUploadTest` (including 416 retry) and `UploadSessionStoreTest`.

## 8. Large layers repeatedly fail: `copy blob failed: ...: closed` (large layers such as ghcr)

**Symptom**: The 7.37GB layer of `llama.cpp:full-rocm` fails with `closed` after 6–10 minutes repeatedly; each retry appears to download from scratch.

**Root cause**: The blob is redirected by ghcr via 307 to Azure (`pkg-containers.githubusercontent.com`), which **supports Range (206 verified)**, but the long-lived connection is closed mid-way by upstream/network; the original implementation "reconnected only once per task attempt", so on disconnect it waited 20s and restarted the whole layer, never finishing.

**Fix**: `HttpRegistryTransfer.copyBlob` is changed to a **resume loop within a single task** — on connection interruption, immediately reconnect with Range from the `.part` offset (up to 60 times, increasing backoff), and upload only after SHA-256 verification passes; `.part` persists in `MAAS_IMAGE_UPLOAD_SESSION_DIR`. Logs add `[IMAGE MIRROR] download <digest> resumeFrom=<offset> status=206` for observability.

**Recommendation**: For very large layers (several GB), **avoid concurrent pulls** (`MAAS_IMAGE_PULL_CONCURRENCY=1`), otherwise bandwidth contention makes it slower.

### 8.1 Cross-node/cross-container resumable upload (Option A)
- Resumption no longer depends on local `/app/uploads`: a new `image_blob_upload(registry,repository,digest,location,offset_bytes)` table persists **by target registry+repository+digest** (readable by any node/task).
- Pulling becomes **streaming**: `Range` pull from upstream → chunked `PATCH` push to target registry; uploaded content lives in the registry's upload session (globally shared), so any node can continue from the DB offset.
- Resume: read DB → `GET` upload URL to verify offset (if unsupported, trust DB offset) → Range pull upstream from that offset to continue; only `404/416` rebuilds the session.
- Session TTL is 24h (`BlobUploadSessionCleaner`). Verified: after container recreation, the task is automatically requeued and continues from `resumeFrom=8423616 status=206`.

## 9. GPU process termination joint debugging (agent private PID namespace)

**Symptom**: `os.kill(hostpid)` does not work inside the node-agent container (`PidMode` is not host). And if env does not report the container's process PID, validation fails.

**Implementation**: node-agent uses docker.sock to identify **managed GPU containers** (devices/`DeviceRequests`), reads the **in-container PID** from the container's `/proc` and reports it (merged into `gpu_device.pids`); to terminate, it runs `sh -c "kill -TERM <pid>"` **inside the container**. Discovered and fixed `connector._on_gpu_kill_process` misusing `self._handler` (missing parentheses) causing "handler unsupported".

**Joint debugging**: Upgrade node-agent to 0.4.9 (base image adds `video/render` groups); create a container with `/dev/kfd,/dev/dri` labels → `gpu_device.pids` reported → `POST /gpu/kill-process` → container `Exited(143)`, audit `gpu_event(kill)`.

**Note**: The base image must include `video`/`render` groups (`python:3.12-slim` lacks `render` by default and requires a derived image).

- **node-agent build failure (flavor base/python version/groups)**: The default base uses `python:3.12-slim` (flavor is 3.10 and lacks the `render` group); the Dockerfile now adds `video/render` groups. If the external image mirror returns 403, use a local/bundled image.

- **Email alerts verified**: After configuring 163 SMTP (465/SSL), GPU threshold rules trigger and send successfully (recipient confirmed receipt); when SMTP is not configured, it is skipped automatically. WeCom channel is pending joint debugging.

## 9. Security scan never succeeds (`No such file or directory: 'trivy'` / stuck in running)
- Symptom: `image_inspect_task` all `failed` with error `[Errno 2] ... 'trivy'`; or tasks stay `running` for a long time (trivy stuck downloading the vulnerability DB).
- Root cause: The image-builder image does not include trivy/syft; builder containers lack injected `MAAS_IMAGE_URL`/`MAAS_INTERNAL_TOKEN` (old containers); intranet without internet access blocks trivy DB download.
- Fix:
  1. Build the security overlay image: `bash deploy/scripts/build-components.sh --role image-builder --security --registry <host>:15000 --tag <tag> --push`.
  2. Offline vulnerability DB: `docker tag aquasec/trivy-db:2 <host>:15000/maas/trivy-db:2 && docker push ...`, and set `TRIVY_DB_REPOSITORY=<host>:15000/maas/trivy-db:2`, `TRIVY_INSECURE=true` in builder component env.
  3. Recreate the component so env takes effect (node-service component config / `PUT /api/v1/components/{componentId}/config`).
  4. Reset leftover `running` tasks to `pending`: `update image.image_inspect_task set status='pending', node_id=null, started_at=null where status='running'`.
- Verification: Builder logs show `[IMAGE INSPECTOR] start ... tools=trivy` and `inspect task=... scanType=full`, and `image_scan` has new records.

## 10. Scanner component (tables scanner_task/scanner_result, API /internal/images/scans)
- **New independent `image-scanner` role** (`maas/image-scanner`): only performs SBOM/vulnerability scanning (trivy/syft), **without buildkit/docker.sock**; builds are handled independently by `image-builder`.
- Environment is auto-injected by node-service: `MAAS_IMAGE_URL`, `MAAS_REGISTRY_URL`, `TRIVY_DB_REPOSITORY`, `TRIVY_JAVA_DB_REPOSITORY`, `TRIVY_INSECURE`, `MAAS_INTERNAL_TOKEN`.
- If the scanner reports `poll failed: 403`: confirm node-service has injected `MAAS_INTERNAL_TOKEN` (compose needs `MAAS_NODE_INTERNAL_TOKEN: ${MAAS_INTERNAL_TOKEN}`), and recreate the component so env takes effect.
- If `MANIFEST_UNKNOWN`: scanning references should use the **local digest** (`@sha256` of `localRef`), resolved on the image-service side (`ScanReference`).
- Scanner OOM (rc=137): Increase scanner memory (recommended ≥16GB) and reduce syft concurrency (`MAAS_BUILDER_SYFT_PARALLELISM=1`).
- Fallback: Rebuilding image-builder with scanning tools (`--security`) restores "builder also scans".

## Dataset import: Xet/CDN failures and mirror rate limiting (429)

- Symptom: `CAS Client Error ... us.aws.cdn.hf.co/xorbs/...` or `/api/datasets/.../tree` returns 429.
- Cause: `huggingface_hub` enables the **Xet** backend via `cas-bridge` by default; the mirror **rate-limits with 429** under high request volume.
- Resolution: dataset-importer **disables Xet by default** (`MAAS_HF_DISABLE_XET=true`) and uses **custom httpx snapshot fetching** (tree listing + direct `resolve` download, Range resume); on mirror 429 it **automatically falls back to direct `huggingface.co`**.
- Troubleshooting: `docker logs -f maas-dataset-importer`; watch for `tree api HTTP 429` and whether it switches to `huggingface.co`.

### Dataset import: redirect handling (307/302 → cas-bridge)

- Symptom: `resolve` returns 307/302 redirecting to `cas-bridge.xethub.hf.co`.
- Resolution: dataset-importer **follows redirects manually (≤5 hops)**:
  - **Strip `Authorization` on cross-host redirects** (only the original HF domain carries the token, avoiding token leakage/signature anomalies);
  - `307/308` preserve method and `Range`; `302/303` become bodyless GET and drop `Range`;
  - **Configurable hop count**: `MAAS_MAX_REDIRECTS` (default **16**); **loop detection** (fail on repeated URL to avoid infinite loops);
  - Each hop logs `[DATASET REDIRECT] <code> <fromHost/path> -> <toHost/path>` (query stripped, truncated, avoiding signature leakage and log flooding).
- **Concurrent downloads**: `MAAS_DOWNLOAD_CONCURRENCY` (default **4**, deployment default **8**), significantly reducing time for repositories with many files.
- **Rate limit (429) protection**: On 429, read `Retry-After` (clamped to 1–60s), back off and retry, and **rotate across endpoints** (mirror ↔ `huggingface.co`); backoff includes random jitter to avoid thundering herd; high concurrency (e.g., 16) easily triggers mirror 429, recommended ≤8.
- **Pipeline (download-while-upload)**: Import now "uploads to MinIO as soon as download completes and deletes locally"; MinIO is **continuously written during processing**, no longer waiting until everything is downloaded, which caused long emptiness and filled disks.
- **Import total timeout**: `MAAS_IMPORT_TIMEOUT_S` (default **21600 seconds / 6h**, 0 means use the server-provided value), preventing large repositories from being cut off by shorter limits.
- **Log noise reduction**: At startup, `dataset-importer` lowers `httpx`/`httpcore` to WARNING; same-host 307 (mirror `resolve-cache`) redirects log only at DEBUG, cross-host redirects at INFO.
- **Large-file streaming chunked direct upload**: Files with `size ≥ MAAS_LARGE_FILE_THRESHOLD_BYTES` (default **32MiB**) use "download while chunk-uploading to MinIO" **without writing to local disk**; chunk size `MAAS_PART_SIZE_BYTES` (default **16MiB**, MinIO minimum 5MiB). Small files still write to disk then upload once.
- **Resumable uploads (cross-host)**: Chunked upload state (`uploadId`/completed parts) is stored in MinIO sidecar object `<prefix>_resume/<rel>.json`, with `ListParts` reconciliation for resuming; resumption works across nodes/tasks.
- **Verification**: Batch call `/paths-info` only for **large files** to get LFS `sha256` (do not use `expand=true` in listings, which slows down/hangs on mirrors), then read back the object and compare after completion; if no hash, verify size; delete and re-upload on mismatch.
- **Timeout**: Per-file read timeout `MAAS_HTTP_READ_TIMEOUT_S` (default 600s, measured per socket read, not total file duration); task total timeout `MAAS_IMPORT_TIMEOUT_S` (default **0=no limit**).
- **HTTP data source**: `source=http`; `repoId` is a base URL or `.json` manifest; `files` is an explicit URL list or glob. Supports HTML directory index recursion + glob, JSON manifest (url/size/sha256), auth headers (`MAAS_HTTP_AUTHORIZATION`/`MAAS_HTTP_TOKEN`); **SSRF protection blocks intranet/loopback/link-local/cloud metadata by default**, intranet sources require explicit allowlisting via `MAAS_HTTP_ALLOWED_HOSTS`. Reuses streaming chunking/resume/verification/progress/pause-resume.
- **File preview formatting**: JSON/XML/CSV/Markdown/code, etc. can use the "Format" toggle in the preview dialog for better display (off by default, preference remembered); **parse failure falls back to raw text**; **formatting disabled for >2MB** (to avoid blocking); formatting applies only to **loaded content**, large files need "Load more".
- **Dialog showing other entities' data (draft cross-contamination)**: When `PullDialog` opens, it fills based on the current base model and then unconditionally calls `draft.restore()`, so the sessionStorage draft overwrites with the **previous/other model's** source/repository → possibly pulling the wrong thing. **Fix**: Entity-bound dialogs **disable drafts**, **clear first then fill by entity on open**, and `watch` listens to both `visible` and entity id; see Chapter 6 of `coding-guideline`. Similar checks: training job create/edit/clone all unified to the wizard (`TrainingWizardView`, `?edit=`/`?clone=`), edit mode does not restore drafts; pure creation (Register/Create*) keeps drafts but clears defaults first.
- **Local upload path semantics**: `v1/` is the dataset root; when selecting a folder, **the top-level folder name is stripped by default** (keeping only contents and internal subdirectories), consistent with the CLI; stripping can be disabled. "Append files" in list/detail can upload additional files to the current version root, with same names **overwritten**; `finalize` reads the old `_manifest.json` and **merges**, accumulating sizes; you can also "create a new version then upload".
- **Browser direct upload (local files/directories)**: The frontend uploads multi-file/directory chunks directly to MinIO. `POST /datasets/{id}/direct-uploads/init` (small files return presigned PUT, large files return chunked `uploadId`) → `presign` gets chunk URLs → `complete` merges → `finalize` writes the manifest and marks available. Chunk ETags are stored in localStorage for **resumable uploads**. **Prerequisites**: `MINIO_PUBLIC_ENDPOINT` reachable externally + MinIO CORS exposing `ETag`.
- **Local host path source**: `source=local`; `repoId` is an **absolute path visible inside the container** (host directory must be bind-mounted into `dataset-importer`), restricted by the `MAAS_LOCAL_ALLOWED_ROOTS` allowlist (empty=disabled) to prevent path traversal. Supports directory recursion, glob, single file; reuses streaming direct upload/resume/verification.
- **SFTP source**: `source=sftp`; `repoId`=`sftp://user@host[:port]/path`; credentials `MAAS_SFTP_USER/PASSWORD/KEY_PATH/KEY`, host allowlist `MAAS_SFTP_ALLOWED_HOSTS`, host public key `MAAS_SFTP_AUTO_ADD_HOST_KEY` (recommended false in production).
- **File preview (including during import)**: `GET /datasets/{id}/files` lists uploaded objects directly from MinIO (filtering `_manifest.json`/`*.part`/`_resume/`), falling back to the manifest if no objects; `GET /datasets/{id}/files/tree?prefix=` provides **hierarchical directory lazy loading**; `/files/content` reads in chunks. Prefix prefers `dataset.storageUri`, otherwise the latest import task's `outputUri` (**written as soon as triggered**), so **completed files can be previewed during import**; the detail page embeds a "File preview" card with auto-refresh.
- **Pause/resume**: `POST /dataset-imports/{id}/pause|resume`; pause sets `paused` and dispatches `TASK_CANCEL` (**preserving checkpoints and MinIO chunk sidecars**), resume goes `paused→pending` and re-dispatches to continue. At runtime, re-dispatch for the same taskId is treated as "stop old, start new", avoiding "already running"; streaming chunks respond to cancellation during transfer to stop quickly. Import **file globs are persisted** (`files_json`), so resume/re-dispatch/auto-retry do not lose filter conditions.
- **Automatic retry on failure**: Per-file `MAAS_FILE_MAX_RETRIES` (default 8, preserving chunk resume); task-level periodic auto-requeue by dataset-service (default unlimited, backoff 30s; `maas.dataset.import.auto-retry-max-attempts=0`, `auto-retry-backoff-seconds=30`), stops when the task is cancelled/abandoned (`FAILED→PENDING→requeue`).
- Works together with the mirror 429 fallback to `huggingface.co`.
- **ModelScope data source**: List via `GET /api/v1/datasets/{ns}/{name}/repo/tree?Revision=master&Recursive=true&PageNumber=&PageSize=` (`Data.Files`+`TotalCount` pagination, entries include `Sha256`); download via `GET /api/v1/datasets/{ns}/{name}/repo?Revision=&FilePath=`, regular files return 200 directly, **LFS 302→`cdn-lfs-cn-1.modelscope.cn` (signed URL, supports Range)**, so 302 also preserves Range for resume; default branch is `master` (`main/HEAD` auto-normalized). Enable `MAAS_MODELSCOPE_TOKEN` to access private datasets.

## 2. Overall UI responsiveness slows down (too much DEBUG logging)

**Symptom**
- APIs across pages generally slow down; `docker logs maas-gateway` outputs massive `DEBUG` (including full request headers/routes/metrics); `maas-model-service` continuously prints every SQL, Hikari, DispatcherServlet, WS PING/PONG even when idle.

**Root cause**
- Service `application.yml` files once set `com.maas: DEBUG`, base-model additionally had `org.springframework.web/jdbc: DEBUG`, `com.zaxxer.hikari: DEBUG`; the gateway additionally had `org.springframework.cloud.gateway: DEBUG`, `reactor.netty.http.client: DEBUG`.
- No `logback-spring.xml` → default **synchronous** ConsoleAppender writing to `json-file`, blocking request threads on every log line; data growth (models/variants/jobs) scales log volume linearly with requests.

**Resolution**
- Uniformly lowered to **INFO** (see each service's `application.yml`); added `logback-spring.xml` with `AsyncAppender` for asynchronous output (queue 1024, no discards, `includeCallerData=false`).
- Gateway `[GATEWAY REQUEST]` only prints X-* headers, with `authorization/cookie/token/x-user-permissions` values masked as `***`.
- Fixed misplaced `logging.events.channel` in `dataset-service`/`serving-service`/`training-orchestration`, restoring `maas.events.channel`.

**Prevention**
- Default to INFO; enable temporarily via environment variables for troubleshooting and turn off promptly: `LOGGING_LEVEL_COM_MAAS=DEBUG`, `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_JDBC=DEBUG`.
- Never enable framework DEBUG outside `com.maas` on the gateway (it dumps full headers, including tokens).

## 3. Base model detail page / finalization scan panel opens slowly (blank for ~10s then network error)

**Symptom**
- Opening the base model detail page or the "Scan Analysis" panel takes about 10s before data appears, or first reports a network connection error.
- Backend APIs are actually fast (`/base-models/{id}`, `/variants`, `/model-asset-variants/{id}/scan-detail` all 10–50ms).

**Root cause**
- Frontend `BaseModelDetailView.load()` **serially awaits `loadScan()`**: `loadScan` calls `scan-detail` for **each variant** (reads MinIO reports + phase SQL), and awaits all via `Promise.all`. If any request is slow/flaky (MinIO NFS jitter, service restart, scan in progress), the page's `v-if="!loading"` stays false → the page stays blank until axios's 15s timeout/error.
- Runtime upgrades (Python 3.12)/service recreation briefly interrupt the backend and SSE, triggering the above blocking, appearing as "occurred after today's upgrade".

**Resolution**
- Frontend: `load()` only awaits model/pull records/variants, then calls `void loadScan()` to **load the scan panel asynchronously** (the panel has its own `scanLoading`); slow/failed scans no longer block the whole page.
- Backend: `GlobalExceptionHandler` lowers SSE/streaming client disconnects (Broken pipe/Connection reset/ClientAbort) to debug, no longer logging error stacks; `ModelAssetEventPort.append` changed to `ON CONFLICT DO NOTHING`, eliminating concurrent duplicate eventId errors.
- Runtime troubleshooting: If `scan-detail` is still slow, check MinIO/NFS (`df -h` on `maas-minio`, `iostat`) and whether a large model scan is running.

**Prevention**
- Heavy data on detail pages (scan details/reports) must always be **loaded independently**, not serially with first-screen rendering.
- Follow-up: batch APIs for `/variants` `sizeBytes` and `scan-detail` can eliminate per-variant N+1 MinIO reads.


## Scan skips deep malware scan due to memory protection (depthLimited)

**Symptom**: Base model scan conclusion is "pending confirmation (warn)", and the variant shows "runtime model-scanner-1; container memory quota ...; deep scan threshold ...; deep malware scan skipped for this file".

**Threshold rule**: **Deep scan threshold = container memory quota − reserve (default reserve 512 MiB)** (e.g., 8GB→7.5GB, 2GB→1.5GB); files exceeding that threshold (or external scan subprocess timeout/limit) skip the deep malware scan (built-in opcode + clamd retained) and record `depthLimited`. `malware_max_bytes` is now automatically derived from this budget (no longer configured separately).

**Memory semantics**: `SCANNER_MEM_LIMIT` is the container **cgroup cap, not a reservation** — occupied according to actual use and returned when released.

**How to adjust (env + recreate)**:
1. `deploy/docker-compose/.env`: `SCANNER_MEM_LIMIT=8g` (raising quota raises the threshold); optional `MALWARE_MEMORY_RESERVE_MB=512` (reserve).
2. Recreate: `cd deploy/docker-compose && docker compose up -d --no-build model-scanner`
3. Rescan: detail page "Re-analyze" or `POST /api/v1/base-models/{id}/asset-scan`

> The threshold scales with quota: higher quota allows deep scanning larger files; abnormal files still safely degrade via subprocess rlimit.

## Base image pull reports "platform mismatch: linux/arm64 not in [linux/amd64, linux/arm64/v8]"

**Symptom**: Pulling an image with only a single platform (config reports `linux/arm64` without variant), such as NVIDIA Jetson `l4t-pytorch`, fails; the image itself is usable.

**Root cause**: Platform filtering compares **variant** strictly — the requested list contains `linux/arm64/v8`, while the single manifest's config only reports `linux/arm64` (variant omitted), which is judged as a mismatch. Per OCI/Docker convention, omitting variant for arm64 is equivalent to `v8`.

**Fix (`ImageMirrorService.matches`)**: Variant-compatible comparison — a request without a variant is treated as a wildcard; an empty variant is normalized to the architecture default (`arm64→v8`, `arm→v7`). Thus `linux/arm64` ⇄ `linux/arm64/v8` are treated as the same platform.

**Resolution**: Upgrade image-service, then retry the pull task (`POST /api/v1/images/base-images/pull-tasks/{id}/retry`).

## Large file pull finalization reports NoSuchUpload (multipart uploadId invalid)

**Symptom**: After a very large file (e.g., 100GB+ safetensors) finishes downloading, upload finalization reports
`S3 operation failed; code: NoSuchUpload ... The specified multipart upload does not exist`, and task retries keep failing.

**Root cause**: `MinioStorage.upload_resumable` used an **invalidated multipart uploadId** (MinIO lifecycle abort/expiry of "incomplete multipart uploads", or old upload aborted). The original implementation swallowed exceptions from `_list_parts` and continued using the bad uploadId in `_upload_part` → threw NoSuchUpload; the state file repeatedly reused the bad ID → task-level retry storm.

**Fix** (`runtimes/common/maas_runtime/storage.py`):
- When uploadId is invalid, first **adopt** other still-existing incomplete uploads of the object (reusing their parts), otherwise initiate a new one;
- If `NoSuchUpload` occurs during chunk upload, abort the old upload, rebuild and upload only missing parts (one-time retry);
- Keep the locally downloaded `.part` (delete only after upload succeeds), avoiding re-download.

**Operations**: If the MinIO bucket (`maas-models`) has a lifecycle policy to "abort incomplete multipart uploads", that is normal; the client self-heals. Adjust bucket lifecycle if longer retention is needed.

## Base model scan reports "referenced shard missing", but the file actually exists

**Symptom**: `model.safetensors.index.json` integrity check fails, e.g., "referenced shards 2, missing 2 [model-00001-of-00002.safetensors, ...]", but the object does exist in MinIO and is previewable; common in repositories with multiple component directories (e.g., `scheduler`/`training_args`).

**Root cause**: `model.safetensors.index.json` is a **root-level shared file** validated by every variant (including component variants); shards belong only to the **weight variant**. The original implementation determined existence using only "this variant's own files + root-level shared files", so component variants could not see other variants' shards → falsely reported missing.

**Fix** (`runtimes/model-scanner/src/model_scanner/verify.py`): Shard paths are joined relative to the **directory containing the index** and then **checked against actual storage (HEAD)** instead of relying only on the variant file set; missing only when truly absent in storage.

**Resolution**: Upgrade model-scanner (≥0.2.5), then "Re-analyze".

## Training job mysteriously fails during first step/rollout: node-agent docker read timeout (Read timed out)

**Symptom**: After entering `running`, the job fails shortly with `errorMessage` like
`INTERNAL_ERROR: UnixHTTPConnectionPool(host='localhost', port=None): Read timed out. (read timeout=60)`;
container logs stop before the first forward/rollout (e.g., only `[GRPO] start` / `[DIFF] start`).

**Root cause**: Not a control-plane "silent watchdog", but **node-agent's docker SDK client read timeout** — `container.logs(stream=True, follow=True)` throws if no new line appears within the window. ROCm first rollout / kernel JIT compilation (triton/MIOpen) leaves the main thread without stdout for a long time, exceeding the historical default **60s** and being misjudged. See the `runtime-contract.md` appendix for semantic distinctions.

**Resolution**:
- Upgrade node-agent (≥**0.4.25**) and `POST /api/v1/nodes/{id}/update-agent`; its `docker.from_env(timeout=MAAS_AGENT_DOCKER_TIMEOUT)` defaults to **3600s**; you can also increase that env as needed.
- Upgrade trainer (depends on shared module `maas_runtime/watchdog.py`): the main-process watchdog emits `log` (DEBUG) heartbeats during silent periods, proactively reports compilation silence before the first step; interval `MAAS_WATCHDOG_INTERVAL` (default 18s). This watchdog is a **shared capability**, also reused by inference-worker / compressor.
**Prevention**: Give generous timeouts to ROCm/GPU new-architecture first-run jobs; retain "report one line + watchdog heartbeat" on long silent paths; do not treat the watchdog as a health check (it does not auto-kill).

## Progress bar stays at a low percentage (e.g., 40%) after build completes

**Symptom**: Build task status is `succeeded`, but the list progress bar stays at 40% (or 90%) and does not show 100%.

**Root cause**: Builder only reports `build 40%` at the start and **does not report 100%** at the terminal state (push/completion) (`push 90%` was only emitted on the docker-cli path; missing on buildctl); the control plane does not normalize progress for `result succeeded`, and `progress` events have no monotonic clamping.

**Fix**:
- Builder: starts with `prepare 10%`; **auto-advances by time** during build (silent +2% every ~15s, cap 85%); buildctl path adds `push 90%`; `main` emits `push 100%` before `result`.
- Control plane: `progress` **monotonically clamped** (`max(old, incoming)`, only increasing); `result succeeded` forces `progress=100`; failed/cancelled keeps the last value (by status color).
- Frontend: `succeeded` always displays **100% + green** (fallback for historical dirty data).

**Verification**: Progress observed 32→…→85→100, displaying 100% (green) on completion.

## Image tag resolution hangs (zot on-demand sync deadlock)

**Symptom**: `GET /v2/<repo>/manifests/<tag>` hangs with no response (curl times out with 0 bytes); reading by **digest** works fine; zot logs show:
`trying to get updated image by syncing on demand` + `image already demanded, waiting on channel`.

**Root cause**: When zot `extensions.sync` has `onDemand: true`, reading a tag attempts to sync from upstream (docker.io); when upstream is unreachable (offline/network restricted), the request waits on the channel indefinitely, appearing as a hang.
Impact: build creation/dispatch (`pinLocalBaseDigest` resolving tags), base image verify-local, builder polling, etc.

**Resolution**:
1. Locally pinned bases do not depend on upstream: disable `onDemand` (`deploy/docker-compose/registry/zot-config.json` → `sync.registries[].onDemand=false`, optionally set `pollInterval: "6h"` for periodic pulls), then restart `maas-registry`;
2. Spec templates use **digest references** (`repo@sha256:…`) or fixed `baseImageDigest` (guard `check-base-image-pin.sh`);
3. Platform-side fallback: The registry client already has timeouts (connect 3s/read 5s), and `pinLocalBaseDigest` skips tag resolution for already-pinned digests.

**Verification**: `curl -m 5 -o /dev/null -w '%{http_code} %{time_total}\n' http://registry.example.com:15000/v2/public/base/training/rocm-pytorch/manifests/latest` → 200 in milliseconds; `POST /api/v1/images/base-images/{id}/verify-local` returns `localAvailable=true`.

## Host CPU/memory saturated (full scan + concurrent training)

**Symptom**: `top` shows `99.9% sy`, load average >1000, swap exhausted; `maas-image-scanner` CPU hundreds of %, memory several GB.

**Root cause**: Full image scanning (trivy/syft/ONNX, 30k+ components, 10+ minutes) runs concurrently with training jobs; the scanner container previously had **no cgroup limits**.

**Resolution**:
1. Wait/cancel the scan task, pause training jobs (`POST /training-jobs/{id}/cancel`);
2. Limits already added for scanner: `MAAS_SCANNER_CPUS=2`, `MAAS_SCANNER_MEMORY=4g`, concurrency 1 (see `deploy-env.md`);
3. Stagger training and full scans; for CPU training set `MAAS_TORCH_THREADS=4` (limits torch threads).

## 10. vLLM EngineCore idle 100% CPU (ROCm/gfx1151)

**Symptom**
- After model loading completes with no requests, `VLLM::EngineCore` continuously consumes about 100% of one CPU core.
- `rocm-smi` GPU use = 0%, VRAM normally occupied.
- Stopping the endpoint immediately drops CPU usage.

**Root cause**
- `strace` shows `AMDKFD_IOC_WAIT_EVENTS` spinning rapidly; `gdb` native stack lands in `libhsa-runtime64.so.1`.
- This is ROCm HSA runtime user-space busy loop, not the vLLM Python scheduler.
- Upstream vLLM `#41964` fixed the gfx1201 scenario in `0.21.0`; the local gfx1151 still reproduces on vLLM `0.31.0`.

**Resolution**
- Currently effective: vLLM `0.20.1` + `GPU_MAX_HW_QUEUES=1` (defaults in compose/Helm).
- Alternative: `ROCBLAS_USE_HIPBLASLT=0`.
- Ineffective: `VLLM_SLEEP_WHEN_IDLE` (not present in 0.20.1/0.31.0), `async_scheduling=false`, standalone `enforce_eager=true`.
- vLLM `0.31.0` does not fix the local issue; do not upgrade for now; keep the old image digest for rollback.

**Prevention**
- Monitor EngineCore idle CPU (>80% with GPU 0% for 10 minutes).
- Follow vLLM `#41964` / ROCm `#5706`; retest idle CPU on gfx1151 before upgrading.

**Record**: `docs/records/inference/2026-10-20-rocm-enginecore-idle-cpu.md`

## 11. Compute node disk keeps growing / same base model downloaded repeatedly

**Symptom**
- After deploying different models multiple times, `/data/models` keeps growing; the same base model is downloaded repeatedly across endpoints.
- Root disk approaches 100%, with large usage by Docker images/build cache/anonymous volumes.

**Root cause**
- Old cache paths included `endpoint_id`, so the same base model was stored once per endpoint.
- `MinioFetcher.download` fully downloaded every time, with no manifest hit, completion marker, or lock.
- Missing TTL/LRU/capacity/disk watermark GC.
- Unused Docker images, build cache, and dangling volumes were not periodically reclaimed.

**Resolution**
- Shared cache: `/data/models/cache/v1/{base,lora}/<tenant>/<key>`, key=`URI + _manifest.json digest`; atomic download + file lock.
- GC: default `200GiB / 14 days / 85%-75%`, protecting currently loaded models.
- Clean old directories with `deploy/scripts/cleanup-legacy-model-cache.sh --yes` (dry-run first).
- Emergency Docker cleanup: `docker builder prune -a -f`, `docker image prune -a -f`, `docker volume prune -f`.

**Prevention**
- After deployment, check for `[MODEL CACHE] hit`; disk >85% triggers LRU, >95% refuses new downloads.
- Periodically audit `docker system df` and `/data/models/cache`.

**Record**: `docs/records/inference/2026-10-20-model-cache-shared-gc.md`

## Logged out / frequent login prompts

- Confirm gateway `GATEWAY_AUTH_*` configuration matches the deployed version.
- Check 401 sources: expired platform session should go through `/auth/refresh`; inference API Key 401 should not clear platform login.
- Check whether the browser `maas_refresh` Cookie exists (HttpOnly).
- After a user is disabled / changes password / changes role, refresh returning 401 is expected; existing access tokens expire after at most 30 minutes.
- Revocation API 403: Check whether admin-service and gateway `MAAS_INTERNAL_TOKEN` match.


## Waking a vLLM endpoint reports `unsupported MLX architecture` / `ollama create failed`

**Symptom**: When waking an `engine=vllm` endpoint, the error contains `ollama create failed`, `transferring model`, or
`unsupported MLX architecture: model "Qwen2ForCausalLM"`.

**Root cause**: When inference-worker is briefly offline, serving falls back to the still-online legacy `model-server-1` (Ollama),
dispatched the wrong vLLM spec to Ollama. The MLX error is only a downstream symptom of Ollama importing HF safetensors.

**Fix**:

- Runtimes declare engine capabilities via `runtimeCapabilities.backends`;
- Serving filters compatible nodes by endpoint `engine`, forbidding vLLM/transformers fallback to legacy Ollama;
- Without a compatible worker, stay cold/creating and wait for a compatible node to come online;
- Error text has ANSI control characters and download progress frames stripped before storage/display.

**Troubleshooting**: Check whether serving `[HUB TASK ASSIGN] nodeId=` points to `model-inference-worker-*`
rather than `model-server-*`.

> Requires runtime `model-server:0.2.6` / `model-inference-worker:0.2.6` or `vllm-0.2.6` and above; old images do not report `backends`.

## Deploying inference service reports GPU VRAM insufficient, but no inference requests are running

**Symptom**: vLLM fails to start with `Free memory on device ... is less than desired GPU memory utilization`,
while only the image generation service is online and no image tasks are running.

**Root cause**: imagegen-worker keeps models resident after tasks finish by default; old images have no idle unload and no manual release entry.
When vLLM does not explicitly configure `gpu_memory_util`, it pre-allocates about 0.92; the combination fails.

**Resolution**:

- Click "Release model VRAM" at the top of the image generation page or on the `/gpu` resources page; unload immediately after confirming the worker is idle;
- Use `imagegen-worker:rocm-0.1.12` and above, default `IMAGEGEN_IDLE_TTL_S=900`; consecutive tasks for the same model reuse directly without reloading; dedicated GPUs can set `0` for residency.
- Explicitly set `gpu_memory_util` when creating inference endpoints on a shared GPU (7B model recommended 0.45~0.55), do not rely on auto;
- Since `model-inference-worker:vllm-0.2.8`, available VRAM is checked before loading; on failure it directly suggests the release entry instead of only throwing the raw vLLM error.

## Text-to-image error: `基模变体不可调度或缺少入口地址`

**Symptom**: Submitting image generation returns `基模变体不可调度或缺少入口地址: <variantId>`.

**Root cause**:

- The variant itself may already be `ready/allow`, but `entry_path` / `entry_digest` is empty;
- Multi-file diffusers models (such as Qwen-Image) have no single entry weight, and the scanner does not select a `.safetensors` as entry;
- The old serving `HttpBaseModelCatalogClient` strictly required `downloadUri + entryDigest`, thus misjudging directory variants as unschedulable.

**Current handling (since 2026-10-23)**:

- When a variant is schedulable but has no single entry, serving uses `storagePrefix` as the worker input directory;
- Use `sha256:variant-<variantId>` as a stable `baseDigest`;
- The worker shared cache key also includes the S3 manifest digest, so directory content changes still form a new cache;
- Single-file variants still prefer the scanner-provided `entryPath/entryDigest`.

**Verification**:

```bash
# 变体应为 ready/allow，且有 storagePrefix
docker exec maas-postgres psql -U maas -d maas -x   -c "select id,status,disposition,storage_prefix,entry_path,entry_digest
      from base_model.model_asset_variant where id=<variantId>"
```

After submitting a task, the task response should contain:

```text
baseModelUri = s3://.../main/
baseDigest   = sha256:variant-<variantId>
```

If `storagePrefix` is also empty, the asset data is missing; rescan/fill the variant rather than modifying the entry address.

## System memory exhausted during image generation loading / whole machine unresponsive

**Symptom**: After submitting a large model task such as Qwen-Image, Python process memory rises rapidly, system available memory is exhausted, Swap fills up, worker heartbeat times out or the whole machine becomes unresponsive; recovers after killing the Python process.

**Root cause**:

- Qwen-Image weights are about 30.9 GiB;
- iGPU unified VRAM comes from system RAM; `rocm-smi` may show about 35 GiB, while `docker stats` only shows a smaller cgroup usage;
- A 64 GiB host also runs platform Java services, Trino, Speech, etc., leaving insufficient available memory;
- The original worker only checked GPU VRAM, not host `MemAvailable` / cgroup headroom, so the loading peak could take down the system.

**Current protection (since 2026-10-23, imagegen-worker 0.1.19; disabled by default, can be enabled per node)**:

- Pre-load checks:
  - `/proc/meminfo` `MemAvailable`;
  - cgroup `memory.max`, `memory.current`, `memory.stat.inactive_file`;
  - cgroup working set = `memory.current - inactive_file`, avoiding counting reclaimable page cache as used;
- Estimated requirement:
  ```text
  模型分阶段峰值（或模型体积 × IMAGEGEN_HOST_MEMORY_FACTOR）
  + max(HOST_RESERVE_MB, CGROUP_RESERVE_MB)
  ```
- Host and cgroup are checked independently, taking the smaller effective headroom; if unsatisfied, returns `MEMORY_INSUFFICIENT` (no longer falsely reports `GPU_OOM`), with a message containing actual host/container headroom and suggested actions.
- By default `IMAGEGEN_MEMORY_GUARD_ENABLED=false`; when enabled defaults `FACTOR=1.15`, `RESERVE_MB=4096`, `CGROUP_RESERVE_MB=4096`.
- **Generating reference images (Qwen image conditioning) must not reuse the 19 GiB text-to-image budget**: 2026-10-27 Spike measured single-image reference GPU peak about 37.4 GiB, dual-image about 44.4 GiB; cgroup readings alone cannot represent iGPU/unified memory occupancy. See `docs/records/imagegen/2026-10-27-qwen-generation-reference-spike.md`.

**Recommendations**:

1. First release resident image models;
2. Stop unnecessary heavy services, or move Qwen to a dedicated node;
3. 64 GiB nodes are recommended to use SDXL by default (about 6.5 GiB); Qwen needs more memory/exclusive resources;
4. Do not just raise container memory limit; if host total memory is insufficient it still becomes system OOM.
5. Can evaluate the `MAAS_IMAGEGEN_STAGED_QWEN=true` staged-loading PoC; that path requires about 23 GiB host available memory (19 GiB stage peak + 4 GiB headroom), disabled by default.

**Checks**:

```bash
free -h
docker stats --no-stream maas-imagegen-worker-1
rocm-smi --showmeminfo vram
docker exec maas-imagegen-worker-1 sh -lc 'cat /sys/fs/cgroup/memory.current /sys/fs/cgroup/memory.max'
```

## Text-to-image LoRA error: `PEFT backend is required`

**Symptom**: Loading LoRA reports:

```text
ValueError: PEFT backend is required for load_lora_weights()
```

**Root cause**: The imagegen-worker image lacks the Python package `peft`; it is not that the LoRA file is not cached.

**Resolution**:

- Use imagegen-worker 0.1.20 and above (already includes peft 0.21.2);
- If building a custom image, ensure `peft>=0.14` is installed.

## Turbo misidentified as adapter / cache repeated downloads

**Symptom**: After selecting `Qwen/Qwen-Image-2.1-Turbo`, logs show:

```text
adapter=sha256:variant-...
MODEL CACHE miss kind=lora ...
load_lora(...)
```

**Root cause**: Turbo is a `base_model:finetune` full model, but the old logic treated all `base_model:*` as adapters; meanwhile the synthetic digest caused base cache misses.

**Current behavior**:

- Only `base_model:adapter:*` is handled as a composite model;
- finetune full models use their own base checksum;
- Quantized adapters are identified by original URI, no longer by cache directory name.

## Image generation task fails after queuing for a while: `QUEUE_TIMEOUT`

**Symptom**: The first image generation task is still running, the second task enters "queued", and after a few minutes becomes failed with error code `QUEUE_TIMEOUT`.

**Old behavior/root cause**: `ImageGenTaskReaper` by default fails tasks queued longer than `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=300`; when long tasks such as Qwen exceed 5 minutes, subsequent tasks are inevitably killed erroneously.

**Current behavior (since 2026-10-23)**:

- `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=0`, queued tasks do not fail due to wait time;
- Queue limit `MAAS_IMAGEGEN_QUEUE_MAX_LEN=50`; only exceeding the limit returns `IMAGEGEN_QUEUE_FULL(42900)`;
- When workers are busy/offline, tasks are retained and users can cancel manually;
- Worker lease anomalies are still handled by `lease-seconds`, `max-attempts`, `LEASE_EXPIRED`;
- After serving restarts, NODE_STATUS heartbeat restores busy state, avoiding dispatching new tasks to a worker currently generating.

**Troubleshooting**:

```bash
curl -s http://localhost:18080/api/v1/imagegen/queue/status
```

Focus on `queued`, `running`, `workerCount`, `idleWorkers`, `busyWorkers`, `oldestQueuedSeconds`, `maxQueueLen`.

**Rollback**: Setting `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=300` makes queued tasks still fail on timeout. Note that the old behavior may erroneously kill queued tasks after long tasks.

## Inference worker keeps reconnecting: `WsPayloads has no attribute RuntimeCapabilities`

**Symptom**: After the container starts, serving repeatedly prints `ws closed ... status=1011`, and worker logs show:

```text
connection lost: type object 'WsPayloads' has no attribute 'RuntimeCapabilities'
```

**Root cause**: `RuntimeCapabilities` is a module-level model in `maas_runtime.protocol`, not an inner class of `WsPayloads`;
misusing `WsPayloads.RuntimeCapabilities` throws and disconnects when constructing NODE_REGISTER after successful authentication.

**Fix/confirmation**: Use `model-server:0.2.6`, `model-inference-worker:0.2.6`, or `vllm-0.2.6` (fixed with unit tests).
When troubleshooting, redirect container logs to `/tmp` and only take the tail/keywords to avoid long logs filling the terminal context.

## node-agent online after update but control plane shows offline

**Symptom**: The `maas-node-agent` container on the node runs normally with normal registration logs, but the control plane shows the node status as `offline`;
node-service logs repeatedly show:

```text
[NODE WS] handle NODE_AGENT_HEARTBEAT failed
DataIntegrityViolationException: value too long for type character varying(64)
```

**Root cause**: Component reconciliation wrote an image reference with digest into `node_component.tag` (e.g.,
`rocm-0.1.11@sha256:...`), exceeding `varchar(64)`; the heartbeat transaction rolled back, so `touchHeartbeat` did not take effect.

**Fix**:

- node-service per-component reconciliation uses an independent `REQUIRES_NEW` transaction, so a bad component no longer brings down heartbeats;
- `tag` keeps only the version part, digest is written to `image_digest`; `tag` column extended to 128;
- After releasing node-service with this fix, nodes recover online on the next heartbeat without re-creation.

## arm64 node reports no new node-agent version

**Root cause**: The target node-agent manifest lacks `linux/arm64`, but update detection only compares version numbers.

**Resolution**:

- When releasing node-agent, it must target `linux/amd64,linux/arm64`:
  ```bash
  BASE_IMAGE=python:3.12-slim bash deploy/scripts/build-components.sh \
    --role node-agent --tag <ver> \
    --platform linux/amd64,linux/arm64 \
    --registry registry.example.com:15000 --push
  bash deploy/scripts/check-agent-platforms.sh
  ```
- New node-service returns `reason=no_arch_image`, and the frontend shows "no arm64 build" rather than "already latest".
- Self-update verifies the target image architecture first; if the helper fails to start, the old agent is kept; if the new container fails to start, it rolls back to the old image.

## Java microservice high memory / container unlimited

**Symptom**: `top` shows a Java process RSS is very high, but the service may still be normal; the container has no `mem_limit`, and the JVM has no `-Xmx`.

**Diagnosis**:

```bash
docker inspect <container> --format '{{.Name}} {{.HostConfig.Memory}}'
docker exec <container> sh -lc 'cat /sys/fs/cgroup/memory.current; cat /sys/fs/cgroup/memory.peak'
```

- On 2026-10-23 it was confirmed that `maas-image-service` once peaked at about 13.15 GB; after Full GC it dropped to about 1 GB.
- image-service startup GC once used `listAll()` to load the 647 MB `image_artifact` large field; changed to the `listSummaries()` summary query.

**Fix baseline**:

- JVM: global `InitialRAMPercentage=5`, `MaxRAMPercentage=50` + container `mem_limit` (see "Java microservice memory baseline" in `deploy-env.md`); model/serving/training/dataset use 60% heap + G1 periodic collection.
- image-service 4G, serving 5G, model/node 3G, training/dataset 4G, medium 2G, light 1G; `memswap_limit=mem_limit`.
- Hikari: global `6/2`, image-service `8`, `maxLifetime=20m`, `keepaliveTime=5m`.
- Monitoring: `/actuator/prometheus` (JVM/GC/Hikari) + cAdvisor RSS; alert group `java-runtime`.

**Hikari `connection closed/timeout`**: First check PostgreSQL availability, connection count, slow queries, and network; do not mask it by increasing heap memory.

## Chat session stays "replying" / image stays generating

**First confirm whether there are orphan tasks**:

```bash
docker exec -e PGPASSWORD=maas maas-postgres psql -U maas -d maas -c \
  "SELECT id,conversation_id,status,stage,updated_at FROM chat.chat_turn WHERE status IN ('accepted','running');"
docker exec -e PGPASSWORD=maas maas-postgres psql -U maas -d maas -c \
  "SELECT id,conversation_id,status,progress,provider_task_id FROM chat.chat_image_task WHERE status IN ('queued','running');"
```

- `chat-service` automatically marks leftover running turns as `CHAT_TURN_ORPHANED` on startup; turns with no progress for more than 5 minutes also fail automatically.
- Image tasks are reconciled by `provider_task_id` every 5 seconds; after provider success it automatically supplements attachments, messages, and `media.completed`, so restarts do not require manual re-runs.
- If the image still does not appear, first click "Refresh status" in the frontend; then check `chat-service` `[CHAT IMAGE] reconcile` logs and serving task status.
- Do not delete the session directly; first revoke managed status, cancel the image, wait/terminate the turn, otherwise event writes will fail.

### Speech worker stopped causing TTS/ASR unavailable

- First confirm container status:
  ```bash
  docker ps -a --format '{{.Names}}\t{{.Status}}' | grep -E 'speech-(tts|asr)'
  ```
- One-time recovery:
  ```bash
  bash deploy/scripts/ensure-speech-workers.sh
  ```
- It is recommended to run this script every minute via cron/systemd timer; the script only starts stopped/missing workers and does not restart healthy containers.
- Chat capabilities recover after the 10s cache; the session header "Voice service temporarily unavailable · Retry" can be refreshed manually.

## imagegen running on CPU (2026-11-01)

**Symptom**:

- In `top`, python `RES` is very high, `%CPU` exceeds 1000%;
- `rocm-smi` shows `VRAM 0% / GPU 0%`;
- imagegen logs show `device=cpu`, registered capability `gpuType=none`.

**Root cause**:

The imagegen container started without the `docker-compose.gpu.yml` overlay, so `/dev/kfd`, `/dev/dri` were not passed through and PyTorch fell back to CPU. A common trigger is manually running:

```bash
docker compose --profile imagegen up -d imagegen-worker
```

missing `-f docker-compose.gpu.yml`.

**Resolution**:

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml -f docker-compose.gpu.yml \
  --profile imagegen up -d --force-recreate imagegen-worker
```

Verification:

```bash
docker inspect maas-imagegen-worker --format '{{json .HostConfig.Devices}}'
docker exec maas-imagegen-worker ls -l /dev/kfd /dev/dri
docker exec maas-imagegen-worker python -c \
  "import torch; print(torch.cuda.is_available(), torch.cuda.device_count())"
```

**Measured comparison**:

| State | CPU/RAM | GPU/VRAM |
|---|---|---|
| CPU fallback | `%CPU ~1101%`, `RES ~26.7GiB` | `VRAM 0% / GPU 0%` |
| GPU normal | `CPU ~0.01%` after generation, container memory `6.49GiB` | `VRAM ~36.1GiB` |

**Prevention of recurrence**:

- `deploy-runtime.sh` automatically applies the GPU overlay;
- imagegen startup automatically includes `--profile imagegen`;
- GPU overlay forces `MAAS_IMAGEGEN_DEVICE=cuda`, `MAAS_IMAGEGEN_REQUIRE_GPU=true`;
- After deployment, automatically checks devices and `torch.cuda.is_available()`.

## translation-llm-worker VRAM unmanaged (2026-11-01)

**Symptom**:

- After starting Chinese translation and loading the 1.8B model, `/gpu` shows about `12.3 GiB` unmanaged VRAM;
- Inside the `translation-llm-worker` container, `torch.cuda` works normally and the model can translate;
- `check-gpu-workloads.sh` still shows integrated.

**Root cause**:

`translation-llm-worker` is integrated with `GpuLeaseClient`, but compose disables
`TRANSLATION_LLM_GPU_LEASE_ENABLED` by default, so model loading does not request a RESIDENCY lease.
The old guard only checked whether `GpuLeaseClient` exists in source code, not deployment defaults.

**Resolution**:

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml -f docker-compose.gpu.yml \
  --profile translation up -d --force-recreate translation-llm-worker
docker exec maas-translation-llm-worker env | grep TRANSLATION_LLM_GPU_LEASE_ENABLED
```

Should output `true`. After loading the model, confirm the lease:

```bash
curl -s http://localhost:18080/api/v1/gpu-leases?state=ACTIVE \
  -H "Authorization: Bearer $TOKEN"
```

Should show `taskId=translation:...`, `leaseType=RESIDENCY`.

**Prevention of recurrence**:

- compose and `.env.example` default `TRANSLATION_LLM_GPU_LEASE_ENABLED=true`;
- `apps.sh` automatically applies `docker-compose.gpu.yml` on GPU nodes;
- `check-gpu-workloads.sh` validates lease env defaults, forbidding "code integrated but disabled by default".


## GPU leases queuing each other / imagegen 10s timeout (2026-11-01)

**Symptom**

- While imagegen is loaded, translation requests `12288 MiB` and enters QUEUED, then after 5 minutes gets `GPU lease queue timeout`;
- While translation is loaded, imagegen requests `38388 MiB` and reports `TimeoutError: timed out`;
- After client failure, the server may still create a lease, forming delayed leases/orphan leases;
- When translation unloads, `release failed ... timed out`, and the lease subsequently becomes `ORPHANED`.

**Root cause**

1. `GpuLeaseService.reservedByDevice/All` only uses exact `taskId` to identify loaded leases;
   the node-agent container `taskId` is `platform:imagegen-worker`, while the lease is
   `imagegen:imagegen-worker-1:sha256:...`, which never matches, causing loaded VRAM to be deducted repeatedly.
2. `translation-llm-worker` previously lacked `maas.managed`/`maas.component_id` labels,
   so node-agent did not include the container in inventory, and loaded leases were still treated as unloaded reservations.
3. `GpuLeaseService.acquire` previously ran up to `30 × 500ms` eviction/inventory polling inside a synchronous lock,
   while `GpuLeaseClient` had a fixed `timeout=10s`; the client timed out first and the server created the lease later.
4. The client only caught `HTTPError/URLError`, so `TimeoutError` propagated directly to the task layer.

**Resolution (built in)**

- GPU compose services such as translation/imagegen must carry `maas.managed`/`maas.component_id` labels;
- Lease capacity calculation uses containment matching on container name/component ID/runtime type to identify loaded leases;
- `acquire` queues immediately when no capacity; eviction is advanced in the background outside the lock by `promoteQueued`;
- Client HTTP timeout defaults to `60s`, overridable via `GPU_LEASE_HTTP_TIMEOUT_S`;
- Timeouts are uniformly converted to `GpuLeaseError` (including `GPU_LEASE_GOVERNOR_TIMEOUT`), with idempotent POST retries;
- After timeout, query active leases by `taskId` to prevent delayed issuance becoming orphans;
- release retries a limited number of times; failures are covered by the reaper;
- Management plane supports cancelling QUEUED leases.

**Verification**

```bash
bash deploy/scripts/check-gpu-workloads.sh
curl -s http://localhost:18080/internal/gpu/leases/by-task?taskId=...   -H "X-Internal-Token: $MAAS_INTERNAL_TOKEN" -H "X-Tenant-Id: 0"
```

Observe the `maas.gpu.lease.operation` metric and the `/gpu` page: imagegen/translation can coexist;
there should be no mutual eviction under shared capacity or new leases created after task failure.


## Translation model residency shows "not reported" (2026-11-01)

**Symptom**

- In `/gpu/allocations`, the `translation-hy-mt2-1.8b` lease is `RESIDENCY`,
  but the actual resource shows "not reported", so actual consumption cannot be calculated.

**Root cause**

translation-llm-worker only writes `gpu_lease` and does not report `/internal/gpu/task-context`;
the scheduler only has a `translationContext` fallback, lacking `actual_vram_mb/peak_vram_mb`.

**Fix**

- Sample device used VRAM before and after model loading, recording the loading increment;
- Report task-context on each GPU lease heartbeat during residency;
- Report a finished context on unload;
- The vLLM main process's `torch.cuda.memory_allocated()` cannot represent actual EngineCore usage,
  so use the device used difference before/after loading, avoiding treating the parent's 0 MiB as the actual value.

**Verification**

```sql
SELECT task_id, actual_vram_mb, peak_vram_mb
FROM gpu.gpu_task_context
WHERE task_id='translation:translation-hy-mt2-1.8b';
```

Measured `actual_vram_mb≈11804`; the GPU page shows "task reported", actually about 11.5 GiB / budget 12 GiB.

## Translation model release shows "unconfirmed" / eventually ORPHANED (2026-11-01)

**Symptom**

- Idle unload logs for the translation model show `released leaseId=... observedMb=11980`;
- The GPU page still shows "release unconfirmed", becoming `ORPHANED` after about 2 minutes.

**Root cause**

Device actual drop is `11970 MiB`, worker observation is `11980 MiB`; release reconciliation directly requires
`drop >= observedMb`; a 10 MiB sampling/rounding difference means it never satisfies the condition, eventually timing out into orphan.

**Fix**

`releaseTargetMb` uses `observedMb - releaseDropThresholdMb` (default 256 MiB)
as the reconciliation threshold to absorb sampling noise; still retains safe fallback when observed/baseline is abnormal.

**Verification**

```bash
SELECT actualDropMb FROM (VALUES (11970)) t(actualDropMb);
```

Release events should show `released` / `release verified`, no longer passing through `orphaned`.

## Translation async job exceeds 30s without fallback / stays RUNNING (2026-11-02)

**Symptom**

- `GET /api/v1/translation/jobs/{id}` stays at `RUNNING` for a long time;
- In `mode=high` or LLM cold start, imagegen batch tasks are still executing;
- Expected `fallbackUsed=true` after 30s, but no CPU result appears.

**Root cause**

1. If fallback selects by `fast` candidate, the fast candidate for `en->zh-CN` also contains LLM, so fallback
   may enter the LLM lock again and wait for the original request to finish;
2. Interactive demand only prompts imagegen to yield; it is not a VRAM lease token and cannot be used directly as an admission credential;
3. The deadline configuration only applies to async jobs; synchronous short text still follows the original timeout/fallback semantics.

**Resolution (since 0.1.15)**

- Async jobs call `ModelManager.translate_cpu()` after timeout, selecting only
  `argos/opus/m2m100`, explicitly skipping `llm`;
- `fallbackReason=GPU_TOKEN_TIMEOUT`, the first item of `fallbackChain` is `gpu-wait/timeout`;
- Default `TRANSLATION_JOB_GPU_DEADLINE_SECONDS=30`;
- To disable, set `TRANSLATION_JOB_CPU_FALLBACK_ENABLED=false`.

**Verification**

```bash
docker exec -i maas-translation-service python - <<'PY'
import json, urllib.request
job='<jobId>'
print(json.load(urllib.request.urlopen(
    f'http://127.0.0.1:8010/api/v1/translation/jobs/{job}'))['data']['result'])
PY
```

Expect `engine=argos` (or another non-LLM engine), `fallbackUsed=true`,
`fallbackReason=GPU_TOKEN_TIMEOUT`. Service logs should show:

```text
event=translation.job fallback=gpu_timeout jobId=... deadlineS=30.0
```

> Temporarily setting deadline to `1` verifies forced fallback; it must be restored to `30` after verification.
