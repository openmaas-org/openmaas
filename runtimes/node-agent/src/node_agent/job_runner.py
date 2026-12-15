"""作业容器运行器（P3）：运行作业容器、采集 stdout、解析事件并上报控制面。

作业镜像按契约输出 stdout JSON Lines（job-event.schema.json）；本模块解析后经内部 HTTP 上报
``training-orchestration`` 的 ``/internal/training-jobs/{id}/job-events``，由其映射为 TASK_* 语义。
"""

from __future__ import annotations

import json
import logging
import time
import urllib.request
from urllib.parse import urlsplit
from typing import Any, Optional

from maas_runtime.job_events import build_error, build_log, build_result, parse_event

from node_agent.docker_manager import build_run_kwargs
from node_agent.settings import NodeAgentSettings

logger = logging.getLogger(__name__)


class JobEventReporter:
    """作业事件上报（内部 HTTP）。"""

    def __init__(self, base_url: str, timeout: float = 5.0, internal_token: str = "",
                 max_batch: int = 10, retries: int = 3) -> None:
        self._base = (base_url or "").rstrip("/")
        self._timeout = timeout
        self._token = internal_token or ""
        self._max_batch = max_batch
        self._retries = retries
        self._buffer: list[dict] = []

    def post(self, job_id: str, event: dict) -> None:
        """缓存事件；达到批大小或终态事件时批量上报（F6）。"""
        if not self._base:
            logger.warning("[JOB EVENT] training_url 未配置，丢弃事件 job=%s", job_id)
            return
        self._buffer.append(event)
        if len(self._buffer) >= self._max_batch or event.get("type") in ("result", "error"):
            self.flush(job_id)

    def flush(self, job_id: str) -> None:
        """立即上报缓冲事件（带重试；失败降级逐条）。"""
        if not self._buffer:
            return
        batch = self._buffer
        self._buffer = []
        if self._post_batch(job_id, batch):
            return
        for event in batch:   # 批量失败 → 逐条兜底
            self._post_one(job_id, event)

    def post_engine_info(self, job_id: str, info: dict) -> None:
        """上报引擎作业（容器）详情，供控制面落库/查询（失败不阻断）。"""
        if not self._base:
            return
        url = f"{self._base}/internal/training-jobs/{job_id}/engine-info"
        data = json.dumps(info, ensure_ascii=False).encode("utf-8")
        try:
            request = urllib.request.Request(url, data=data, headers=self._headers(), method="POST")
            urllib.request.urlopen(request, timeout=self._timeout).read()
        except Exception as ex:  # noqa: BLE001 - 上报失败不影响作业
            logger.warning("[JOB EVENT] engine-info report failed job=%s: %s", job_id, ex)

    def _headers(self) -> dict:
        headers = {"Content-Type": "application/json"}
        if self._token:
            headers["X-Internal-Token"] = self._token
        return headers

    def _post_batch(self, job_id: str, batch: list[dict]) -> bool:
        url = f"{self._base}/internal/training-jobs/{job_id}/job-events/batch"
        data = json.dumps(batch, ensure_ascii=False).encode("utf-8")
        for attempt in range(self._retries + 1):
            try:
                request = urllib.request.Request(url, data=data, headers=self._headers(), method="POST")
                urllib.request.urlopen(request, timeout=self._timeout).read()
                return True
            except Exception as ex:  # noqa: BLE001
                if attempt < self._retries:
                    time.sleep(0.5 * (attempt + 1))
                else:
                    logger.warning("[JOB EVENT] batch report failed job=%s n=%d: %s", job_id, len(batch), ex)
        return False

    def _post_one(self, job_id: str, event: dict) -> None:
        url = f"{self._base}/internal/training-jobs/{job_id}/job-events"
        data = json.dumps(event, ensure_ascii=False).encode("utf-8")
        try:
            request = urllib.request.Request(url, data=data, headers=self._headers(), method="POST")
            urllib.request.urlopen(request, timeout=self._timeout).read()
        except Exception as ex:  # noqa: BLE001 - 上报失败不阻断
            logger.warning("[JOB EVENT] report failed job=%s type=%s: %s",
                           job_id, event.get("type"), ex)


def _governor_uri(hub_url: str) -> str:
    """从节点代理 hub 地址推导 Governor HTTP 地址。"""
    try:
        parts = urlsplit(hub_url or "")
        if not parts.hostname:
            return ""
        port = parts.port or (443 if parts.scheme == "wss" else 80)
        return f"http://{parts.hostname}:{port}"
    except Exception:  # noqa: BLE001
        return ""


class JobRunner:
    """运行作业容器并上报事件；容器结束按 exit code 兜底生成 result/error。"""

    def __init__(self, settings: NodeAgentSettings, vendor: str = "",
                 reporter: Optional[JobEventReporter] = None, client: Any = None) -> None:
        self._settings = settings
        self._vendor = vendor
        self._reporter = reporter or JobEventReporter(
            getattr(settings, "training_url", ""), internal_token=getattr(settings, "internal_token", ""))
        self._client = client

    def _docker(self) -> Any:
        if self._client is None:
            import docker  # 延迟导入
            self._client = docker.from_env(timeout=int(getattr(self._settings, "docker_timeout", 3600) or 3600))
        return self._client

    def run(self, job_id: str, spec: dict[str, Any]) -> None:
        """运行作业（阻塞直到容器结束）。

        @param job_id 训练任务 ID（作为 componentId/label 与上报路径）
        @param spec   作业规格（image/tag/command/env/volumes/resources…）
        """
        spec = dict(spec)
        spec["componentId"] = str(job_id)
        spec.setdefault("name", f"job-{job_id}")
        spec["restartPolicy"] = "no"  # 作业一次性
        env = dict(spec.get("env") or {})
        env.setdefault("MAAS_JOB_ID", str(job_id))
        env.setdefault("MAAS_TRAINING_URL", getattr(self._settings, "training_url", ""))
        token = getattr(self._settings, "internal_token", "")
        if token:
            env.setdefault("MAAS_INTERNAL_TOKEN", token)
        hub = getattr(self._settings, "hub_url", "")
        governor = _governor_uri(hub)
        if governor:
            env.setdefault("MAAS_GPU_GOVERNOR_URI", governor)
        env.setdefault("MAAS_GPU_LEASE_ENABLED", "true")
        env.setdefault("MAAS_GPU_LEASE_MAX_WAIT_MS", "300000")
        env.setdefault("MAAS_GPU_LEASE_POLL_MS", "2000")
        env.setdefault("MAAS_GPU_LEASE_TTL_S", "600")
        env.setdefault("MAAS_GPU_LEASE_HEARTBEAT_S", "60")
        env.setdefault("MAAS_GPU_BASE_MB", "512")
        env.setdefault("MAAS_GPU_PER_CARD_MB", "8192")
        env.setdefault("MAAS_GPU_MODEL_MB", "8192")
        # 环境信息透传（供训练运行时输出摘要：节点/镜像/主机名）
        node_id = getattr(self._settings, "node_id", "")
        if node_id:
            env.setdefault("MAAS_NODE_ID", node_id)
        if spec.get("image"):
            env.setdefault("MAAS_JOB_IMAGE", str(spec.get("image")))
        import socket as _socket
        env.setdefault("MAAS_NODE_NAME", _socket.gethostname())
        spec["env"] = env

        kwargs = build_run_kwargs(spec, self._settings, self._vendor, job=True)
        self._adapt_runtime(kwargs)
        container: Any = None
        self._remove_existing(kwargs.get("name"))
        try:
            self._ensure_image(kwargs["image"])
            container = self._docker().containers.run(**kwargs)
            self._report_engine(job_id, container, kwargs, "running", None)
            saw_result = self._stream(container, job_id)
            exit_code = int((container.wait() or {}).get("StatusCode", 1))
            self._report_engine(job_id, container, kwargs, "exited", exit_code)
            if not saw_result:
                if exit_code == 0:
                    self._reporter.post(job_id, build_result("succeeded"))
                else:
                    self._reporter.post(job_id, build_error(f"job exited with code {exit_code}"))
        except Exception as ex:  # noqa: BLE001 - 运行失败上报错误
            # 启动失败可能残留同名容器（created/starting），清理以便重试不冲突
            self._remove_existing(kwargs.get("name"))
            self._reporter.post(job_id, build_error(str(ex)))
            raise
        finally:
            self._reporter.flush(job_id)
            if container is not None and not getattr(self._settings, "job_keep_container", False):
                try:
                    container.remove(force=True)   # F5：作业结束清理容器
                except Exception as ex:  # noqa: BLE001
                    logger.warning("[JOB DOCKER] remove container failed job=%s: %s", job_id, ex)

    def _report_engine(self, job_id: str, container: Any, kwargs: dict[str, Any],
                       status: str, exit_code: int | None) -> None:
        """上报引擎作业容器详情（尽力而为）。"""
        try:
            self._reporter.post_engine_info(job_id, {
                "engineJobId": getattr(self._settings, "node_id", "") or str(job_id),
                "nodeId": getattr(self._settings, "node_id", ""),
                "image": kwargs.get("image", ""),
                "containerId": getattr(container, "id", ""),
                "status": status,
                "exitCode": exit_code,
            })
        except Exception as ex:  # noqa: BLE001
            logger.warning("[JOB DOCKER] engine-info failed job=%s: %s", job_id, ex)

    def _adapt_runtime(self, kwargs: dict[str, Any]) -> None:
        """Jetson：若 daemon 未注册 nvidia runtime，则移除该绑定（回退无 GPU 显式绑定；默认 runtime 若为 nvidia 仍可用 GPU）。"""
        if kwargs.get("runtime") != "nvidia":
            return
        try:
            runtimes = (self._docker().info().get("Runtimes") or {})
        except Exception:  # noqa: BLE001
            runtimes = {}
        if "nvidia" not in runtimes:
            kwargs.pop("runtime", None)
            logger.warning("[JOB DOCKER] nvidia runtime unavailable on this daemon; "
                           "running without explicit GPU runtime binding")

    def _remove_existing(self, name: str | None) -> None:
        """尽力移除同名残留容器（避免重试 409 名称冲突）。"""
        if not name:
            return
        try:
            old = self._docker().containers.get(name)
            old.remove(force=True)
            logger.info("[JOB DOCKER] removed stale container name=%s", name)
        except Exception:  # noqa: BLE001 - 不存在/移除失败忽略
            pass

    def _ensure_image(self, reference: str) -> None:
        client = self._docker()
        try:
            client.images.get(reference)
        except Exception:  # noqa: BLE001 - 本地缺失
            logger.info("[JOB DOCKER] pulling image %s", reference)
            client.images.pull(reference)

    def _stream(self, container: Any, job_id: str) -> bool:
        """采集 stdout/stderr 并上报；返回是否见到 result 事件。"""
        saw_result = False
        for chunk in container.logs(stream=True, follow=True):
            text = chunk.decode("utf-8", errors="ignore") if isinstance(chunk, (bytes, bytearray)) else str(chunk)
            for line in text.splitlines():
                event = parse_event(line)
                if event is not None:
                    self._reporter.post(job_id, event)
                    if event.get("type") in ("result", "error"):
                        saw_result = True   # 终态：error 亦视为已上报，避免兜底覆盖真实错误
                elif line.strip():
                    self._reporter.post(job_id, build_log("INFO", line))
        return saw_result
