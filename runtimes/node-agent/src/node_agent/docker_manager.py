# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""组件容器生命周期（基于 docker SDK）。

- 仅管理带 label ``maas.managed=true`` 的容器；
- GPU 设备参数按 vendor 注入（NVIDIA / AMD）；
- 通过挂载的 /var/run/docker.sock 访问宿主 Docker。
"""

from __future__ import annotations

import base64
import hashlib
import io
import logging
import os
import platform
import shlex
import tarfile
import tempfile
import time
from typing import Any

from node_agent.settings import NodeAgentSettings

logger = logging.getLogger(__name__)

LABEL_MANAGED = "maas.managed"
LABEL_COMPONENT = "maas.component_id"


def build_run_kwargs(spec: dict[str, Any], settings: NodeAgentSettings,
                     vendor: str = "", *, job: bool = False) -> dict[str, Any]:
    """由组件规格构造 docker run 参数（纯函数，便于测试）。

    @param job 是否为一次性训练/评估作业；作业额外应用资源治理硬限制
    """
    image_name = (spec.get("image") or "").strip()
    if not image_name or image_name == "None":
        raise ValueError(f"invalid image for component {spec.get('name')}: {spec.get('image')!r}")
    tag = (spec.get("tag") or "").strip()
    last = image_name.split("/")[-1]
    if ":" in last:                      # 镜像已含 tag（如 maas/base:cpu-latest）
        reference = image_name
    elif tag:
        reference = f"{image_name}:{tag}"
    else:
        reference = image_name
    name = f"{settings.component_prefix}{spec['name']}"
    ports = {}
    for port in spec.get("ports") or []:
        container_port = f"{port['containerPort']}/{port.get('protocol', 'tcp')}"
        ports[container_port] = port.get("hostPort")
    resources = spec.get("resources") or {}
    # 时区：组件规格 env.TZ 优先，否则用 agent 配置（MAAS_TZ，默认 Asia/Shanghai）
    environment = dict(spec.get("env") or {})
    environment.setdefault("TZ", settings.tz or "Asia/Shanghai")
    environment.setdefault("MAAS_TZ", environment["TZ"])
    kwargs: dict[str, Any] = {
        "image": reference,
        "name": name,
        "detach": True,
        "environment": environment,
        "ports": ports,
        "labels": {LABEL_MANAGED: "true", LABEL_COMPONENT: spec.get("componentId", ""),
                   "maas.role": spec.get("role", "")},
        "restart_policy": {"Name": spec.get("restartPolicy") or "unless-stopped"},
    }
    if spec.get("volumes"):
        kwargs["volumes"] = spec["volumes"]
    # 受控特权（服务端仅对 buildkit 角色放行）：BuildKit 需要 privileged
    if spec.get("privileged"):
        kwargs["privileged"] = True
    if spec.get("command"):
        # 作业 command 作为 entrypoint 覆盖镜像内置 ENTRYPOINT（如 python -m model_trainer.job），
        # 否则会被追加为 ENTRYPOINT 参数（镜像默认 python -m model_trainer.main）。
        kwargs["entrypoint"] = spec["command"]
        # 作业不提供镜像内 HEALTHCHECK 端点（main 的 /healthz/live），禁用以免误判 unhealthy 重启。
        kwargs["healthcheck"] = {"test": ["NONE"]}
    if resources.get("cpu"):
        kwargs["nano_cpus"] = int(float(resources["cpu"]) * 1e9)
    if resources.get("memory"):
        kwargs["mem_limit"] = int(resources["memory"]) * 1024 * 1024
    cgroup_parent = spec.get("cgroupParent") or ""
    if not job and spec.get("role") in ("buildkit", "image-builder"):
        cgroup_parent = cgroup_parent or settings.build_cgroup_parent
    if resources.get("memory") and (
            (job and settings.job_no_swap) or spec.get("role") == "imagegen-worker"):
        # 作业与 imagegen 大模型容器都必须同时限制内存/swap，避免宿主 swap 抖动。
        kwargs["memswap_limit"] = kwargs["mem_limit"]
    if job:
        kwargs["cpu_shares"] = int(resources.get("cpuShares") or settings.job_cpu_shares)
        cpuset = str(resources.get("cpusetCpus") or settings.job_cpuset_cpus or "").strip()
        if cpuset:
            kwargs["cpuset_cpus"] = cpuset
        kwargs["pids_limit"] = int(resources.get("pidsLimit") or settings.job_pids_limit)
        kwargs["shm_size"] = int(resources.get("shmSizeBytes") or settings.job_shm_size_bytes)
        kwargs["oom_score_adj"] = int(resources.get("oomScoreAdj") or settings.job_oom_score_adj)
        kwargs["init"] = bool(settings.job_init)
        kwargs["log_config"] = {
            "Type": "json-file",
            "Config": {"max-size": settings.job_log_max_size,
                       "max-file": str(settings.job_log_max_file)},
        }
        cgroup_parent = str(resources.get("cgroupParent") or settings.job_cgroup_parent or cgroup_parent)
    if cgroup_parent:
        kwargs["cgroup_parent"] = cgroup_parent
    if settings.docker_network:
        kwargs["network"] = settings.docker_network
    # GPU 设备
    v = vendor or ("nvidia" if resources.get("gpuCount") else "")
    if v == "nvidia" and resources.get("gpuCount"):
        # Jetson（arm64/nvidia，L4T）：不支持 --gpus/device_requests，需用 nvidia runtime（其预启动钩子注入设备）
        import platform as _platform
        if _platform.machine().lower() in ("aarch64", "arm64"):
            kwargs["runtime"] = os.environ.get("MAAS_JETSON_RUNTIME", "nvidia")
        else:
            kwargs["device_requests"] = [
                {"Driver": "nvidia", "Count": int(resources["gpuCount"]),
                 "Capabilities": [["gpu"]]}
            ]
    elif v == "amd" and resources.get("gpuCount"):
        kwargs["devices"] = ["/dev/kfd:/dev/kfd", "/dev/dri:/dev/dri"]
        # 用数字 GID 规避 daemon 组名解析失败（no matching entries in group file）；
        # 默认 video=44 / render=993，可用 MAAS_GPU_GROUP_ADD 覆盖（逗号分隔）。
        group_add = os.environ.get("MAAS_GPU_GROUP_ADD", "44,993")
        kwargs["group_add"] = [g.strip() for g in group_add.split(",") if g.strip()]
    return kwargs


class DockerManager:
    """组件容器管理器。"""

    _exec_session_store: dict[str, Any] | None = None

    def __init__(self, settings: NodeAgentSettings, vendor: str = "") -> None:
        self._settings = settings
        self._vendor = vendor
        self._client: Any = None
        self._exec_sessions: dict[str, Any] = {}
        self._file_sessions: dict[str, Any] = {}

    def _docker(self) -> Any:
        if self._client is None:
            import docker  # 延迟导入：无 docker 环境时便于单测
            self._client = docker.from_env(timeout=int(getattr(self._settings, "docker_timeout", 3600) or 3600))
        return self._client

    def _ensure_image(self, reference: str) -> None:
        """确保镜像存在；缺失则 pull，失败抛出带提示的错误。"""
        try:
            self._docker().images.get(reference)
            return
        except Exception:  # noqa: BLE001 - 本地不存在
            pass
        try:
            logger.info("[NODE DOCKER] pulling image %s", reference)
            self._docker().images.pull(reference)
        except Exception as ex:  # noqa: BLE001 - pull 失败
            raise RuntimeError(
                f"image not available: {reference}（请确认已构建/推送到 registry 且节点可拉取）") from ex

    def _find(self, component_id: str) -> Any:
        listed = self._docker().containers.list(
            all=True, filters={"label": f"{LABEL_COMPONENT}={component_id}"})
        return listed[0] if listed else None

    def deploy(self, spec: dict[str, Any]) -> str:
        """创建或重建组件容器，返回容器 ID。缺失镜像时先 pull，失败抛出明确错误。"""
        component_id = spec.get("componentId", "")
        kwargs = build_run_kwargs(spec, self._settings, self._vendor)
        self._ensure_image(kwargs["image"])
        # 同名容器冲突预检：避免 containers.run 409 留下半成品（先删后建场景）
        name = kwargs.get("name")
        if name:
            for other in self._docker().containers.list(all=True, filters={"name": f"^{name}$"}):
                labels = other.labels or {}
                if labels.get(LABEL_COMPONENT) not in (None, component_id):
                    raise RuntimeError(
                        f"容器名冲突: {name} 已被组件 {labels.get(LABEL_COMPONENT)} 占用")
        existing = self._find(component_id)
        if existing is not None:
            existing.remove(force=True)
        container = self._docker().containers.run(**kwargs)
        logger.info("[NODE DOCKER] deploy componentId=%s name=%s container=%s",
                    component_id, spec.get("name"), container.id[:12])
        return container.id

    def start(self, component_id: str) -> str | None:
        container = self._find(component_id)
        if container is None:
            return None
        container.start()
        return container.id

    def stop(self, component_id: str) -> str | None:
        container = self._find(component_id)
        if container is None:
            return None
        container.stop(timeout=30)
        return container.id

    def restart(self, component_id: str) -> str | None:
        container = self._find(component_id)
        if container is None:
            return None
        container.restart(timeout=30)
        return container.id

    def uninstall(self, component_id: str) -> bool:
        container = self._find(component_id)
        if container is None:
            return False
        container.remove(force=True)
        return True

    def logs(self, component_id: str, tail: int = 200) -> list[str]:
        """读取组件容器日志（Docker stdout/stderr）。"""
        container = self._find(component_id)
        if container is None:
            return []
        try:
            raw = container.logs(tail=max(1, tail), timestamps=False)
            if isinstance(raw, bytes):
                raw = raw.decode("utf-8", "replace")
            lines = raw.splitlines()
            return lines[-tail:] if tail > 0 else lines
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] logs failed component=%s: %s", component_id, ex)
            return []

    def status(self, component_id: str) -> tuple[str, str | None]:
        """返回 (状态, 容器 ID)。"""
        container = self._find(component_id)
        if container is None:
            return "stopped", None
        container.reload()
        state = container.status
        mapped = {"running": "running", "exited": "stopped", "created": "deploying"}.get(state, state)
        return mapped, container.id

    def diagnose(self, component_id: str, tail: int = 100) -> dict[str, Any]:
        """诊断容器（含已退出）：状态/退出码/OOM/镜像/挂载/特权 + 日志尾部。

        :param component_id: 组件 ID
        :param tail: 附带日志行数（0 表示不取日志，用于快速存在性判断）
        :return: 诊断字典（容器不存在时 exists=False）
        """
        container = self._find(component_id)
        if container is None:
            return {"exists": False, "status": "missing", "logs": []}
        try:
            container.reload()
            attrs = container.attrs or {}
            state = attrs.get("State", {}) or {}
            config = attrs.get("Config", {}) or {}
            host = attrs.get("HostConfig", {}) or {}
            info: dict[str, Any] = {
                "exists": True,
                "status": state.get("Status"),
                "running": bool(state.get("Running")),
                "exitCode": state.get("ExitCode"),
                "oomKilled": bool(state.get("OOMKilled")),
                "error": state.get("Error") or None,
                "health": ((state.get("Health") or {}).get("Status")),
                "restartCount": attrs.get("RestartCount"),
                "startedAt": state.get("StartedAt"),
                "finishedAt": state.get("FinishedAt"),
                "image": config.get("Image"),
                "imageId": attrs.get("Image"),
                "privileged": bool(host.get("Privileged")),
                "entrypoint": config.get("Entrypoint"),
                "cmd": config.get("Cmd"),
                "binds": host.get("Binds") or [],
            }
            if tail > 0:
                info["logs"] = self.logs(component_id, tail)
            else:
                info["logs"] = []
            return info
        except Exception as ex:  # noqa: BLE001 - 诊断失败也要回传原因
            logger.warning("[NODE DOCKER] diagnose failed component=%s: %s", component_id, ex)
            return {"exists": True, "status": "unknown", "error": str(ex), "logs": []}

    def _detect_shell(self, container: Any) -> str:
        """容器内优先 bash，缺失回退 sh。"""
        for candidate in ("/bin/bash", "/bin/sh"):
            try:
                code, _ = container.exec_run([candidate, "-c", "true"])
                if code == 0:
                    return candidate
            except Exception:  # noqa: BLE001 - 继续尝试下一个
                continue
        return "/bin/sh"

    def exec_start(self, component_id: str, command: str = "") -> dict[str, Any] | None:
        """开启交互式 exec 会话（tty），command 为空时自动选择 bash→sh；返回 sessionId 与 shell。"""
        container = self._find(component_id)
        if container is None:
            return None
        shell = (command or "").strip() or self._detect_shell(container)
        cmd = [shell] if shell.startswith("/") and " " not in shell else ["/bin/sh", "-c", shell]
        try:
            cli = self._docker().api
            created = cli.exec_create(container=container.id, cmd=cmd,
                                      tty=True, stdin=True, stdout=True, stderr=True)
            exec_id = created["Id"]
            sock = cli.exec_start(exec_id, tty=True, socket=True)
            self._exec_sessions[exec_id] = {"sock": sock, "container": container.id, "exited": False}
            return {"sessionId": exec_id, "shell": shell}
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] exec_start failed component=%s: %s", component_id, ex)
            return None

    def exec_poll(self, session_id: str) -> dict[str, Any]:
        """轮询会话输出（非阻塞），返回 data/alive。"""
        s = self._exec_sessions.get(session_id)
        if s is None:
            return {"data": "", "alive": False}
        sock = s["sock"]
        data = b""
        try:
            raw = sock._sock  # type: ignore[attr-defined]
            raw.setblocking(False)
            while True:
                try:
                    chunk = raw.recv(65536)
                except BlockingIOError:
                    break
                except Exception:  # noqa: BLE001
                    break
                if not chunk:
                    s["exited"] = True
                    break
                data += chunk
        except Exception:  # noqa: BLE001
            s["exited"] = True
        alive = not s["exited"]
        if alive:
            try:
                inspect = self._docker().api.exec_inspect(session_id)
                alive = bool(inspect.get("Running"))
            except Exception:  # noqa: BLE001
                alive = False
        return {"data": data.decode("utf-8", "ignore"), "alive": alive}

    def exec_input(self, session_id: str, data: str) -> bool:
        """向会话写入输入。"""
        s = self._exec_sessions.get(session_id)
        if s is None:
            return False
        try:
            s["sock"]._sock.sendall(data.encode("utf-8"))  # type: ignore[attr-defined]
            return True
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] exec_input failed session=%s: %s", session_id, ex)
            return False

    def exec_resize(self, session_id: str, rows: int, cols: int) -> bool:
        """调整 TTY 大小。"""
        try:
            self._docker().api.exec_resize(session_id, height=int(rows), width=int(cols))
            return True
        except Exception:  # noqa: BLE001
            return False

    def exec_close(self, session_id: str) -> bool:
        """关闭会话并清理。"""
        s = self._exec_sessions.pop(session_id, None)
        if s is None:
            return False
        try:
            s["sock"].close()
        except Exception:  # noqa: BLE001
            pass
        return True

    def exec_once(self, component_id: str, command: str, timeout: int = 15) -> dict[str, Any] | None:
        """在容器内执行一次性命令（/bin/sh -c），返回 stdout/stderr/exitCode。"""
        container = self._find(component_id)
        if container is None:
            return None
        try:
            res = container.exec_run(["/bin/sh", "-c", command], demux=True)
            output = res.output
            if isinstance(output, tuple):
                out, err = output
            else:
                out, err = output, None
            return {"exitCode": res.exit_code,
                    "stdout": (out or b"").decode("utf-8", "ignore")[-20000:],
                    "stderr": (err or b"").decode("utf-8", "ignore")[-8000:]}
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] exec failed component=%s: %s", component_id, ex)
            return {"exitCode": -1, "stdout": "", "stderr": str(ex)}

    def inspect(self, component_id: str) -> dict[str, Any] | None:
        """容器实例检视：状态/镜像 digest/平台/启动时间/重启策略/健康。"""
        container = self._find(component_id)
        if container is None:
            return None
        try:
            container.reload()
            attrs = container.attrs or {}
            state = attrs.get("State") or {}
            image_id = attrs.get("Image") or ""
            platform = None
            image_digest = None
            try:
                img = self._docker().images.get(image_id)
                platform = f"{img.attrs.get('Os', '')}/{img.attrs.get('Architecture', '')}"
                # 优先 manifest digest（RepoDigests），避免把 config digest 当镜像摘要
                for entry in img.attrs.get("RepoDigests") or []:
                    if "@" in entry:
                        image_digest = entry.split("@")[-1]
                        break
            except Exception:  # noqa: BLE001
                platform = None
            if not image_digest:
                image_digest = image_id
            restart = ((attrs.get("HostConfig") or {}).get("RestartPolicy") or {}).get("Name")
            health = (state.get("Health") or {}).get("Status")
            return {"status": container.status, "containerId": container.id[:12],
                    "imageDigest": image_digest, "imagePlatform": platform,
                    "startedAt": state.get("StartedAt"), "restartPolicy": restart, "health": health}
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] inspect failed component=%s: %s", component_id, ex)
            return None

    def stats(self, component_id: str) -> dict[str, Any] | None:
        """容器实时指标：CPU%/内存。"""
        container = self._find(component_id)
        if container is None:
            return None
        try:
            s = container.stats(stream=False)
            cpu = s.get("cpu_stats", {})
            pre = s.get("precpu_stats", {})
            cpu_delta = cpu.get("cpu_usage", {}).get("total_usage", 0) - pre.get("cpu_usage", {}).get("total_usage", 0)
            sys_delta = cpu.get("system_cpu_usage", 0) - pre.get("system_cpu_usage", 0)
            online = cpu.get("online_cpus") or len(cpu.get("cpu_usage", {}).get("percpu_usage") or []) or 1
            cpu_percent = (cpu_delta / sys_delta * online * 100.0) if sys_delta > 0 else 0.0
            mem = s.get("memory_stats", {})
            used = int(mem.get("usage", 0))
            limit = int(mem.get("limit", 0))
            mem_percent = (used / limit * 100.0) if limit > 0 else 0.0
            return {"cpuPercent": round(cpu_percent, 2), "memUsedBytes": used,
                    "memLimitBytes": limit, "memPercent": round(mem_percent, 2)}
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE DOCKER] stats failed component=%s: %s", component_id, ex)
            return None

    def pull(self, reference: str) -> Any:
        """拉取镜像并返回本地镜像对象。"""
        logger.info("[NODE DOCKER] pull %s", reference)
        return self._docker().images.pull(reference)

    def self_digest(self) -> str | None:
        """自身容器镜像摘要（RepoDigests 优先）。"""
        import os  # noqa: PLC0415
        container = self._docker().containers.get(os.environ.get("HOSTNAME", "maas-node-agent"))
        digests = container.image.attrs.get("RepoDigests") or []
        for entry in digests:
            if "@" in entry:
                return entry.split("@")[-1]
        return None

    def spawn_self_update(self, image: str, parent: str = "maas-node-agent") -> None:
        """拉取并校验新镜像后启动 helper；helper 失败时保留旧 agent 运行。"""
        image_obj = self.pull(image)
        expected_arch = self._docker_arch()
        actual_arch = ""
        try:
            actual_arch = str((image_obj.attrs or {}).get("Architecture") or "")
        except Exception:  # noqa: BLE001 - 架构未知时由镜像运行结果兜底
            actual_arch = ""
        if expected_arch and actual_arch and actual_arch != expected_arch:
            raise RuntimeError(
                f"目标镜像架构不匹配：node={expected_arch} image={actual_arch}，已保留当前 agent")
        container = self._docker().containers.get(parent)
        old_policy = ((container.attrs.get("HostConfig") or {}).get("RestartPolicy") or {}).get(
            "Name", "unless-stopped")
        # 取消父容器自动重启，避免与 helper 抢占
        try:
            container.update(restart_policy={"Name": "no"})
        except Exception as ex:  # noqa: BLE001 - 尽力而为
            logger.warning("[NODE DOCKER] update restart policy failed: %s", ex)
        try:
            helper = self._docker().containers.run(
                image,
                command=["python", "-m", "node_agent.self_update"],
                name="maas-node-agent-updater",
                detach=True,
                auto_remove=True,
                environment={"MAAS_TARGET_IMAGE": image, "MAAS_PARENT_CONTAINER": parent},
                volumes={"/var/run/docker.sock": {"bind": "/var/run/docker.sock", "mode": "rw"}},
                labels={LABEL_MANAGED: "true", "maas.role": "updater"},
            )
            time.sleep(1.0)
            helper.reload()
            if helper.status not in ("running", "created"):
                raise RuntimeError(f"self-update helper exited: {helper.status}")
        except Exception as ex:  # noqa: BLE001 - 恢复父容器重启策略并保留旧 agent
            try:
                container.update(restart_policy={"Name": old_policy or "unless-stopped"})
            except Exception:  # noqa: BLE001
                logger.warning("[NODE DOCKER] restore restart policy failed", exc_info=True)
            raise RuntimeError(f"self-update helper start failed: {ex}") from ex
        logger.info("[NODE DOCKER] self-update helper started for parent=%s image=%s", parent, image)

    @staticmethod
    def _docker_arch() -> str:
        """宿主机 Docker 平台架构（amd64/arm64）。"""
        machine = platform.machine().lower()
        return {
            "x86_64": "amd64",
            "amd64": "amd64",
            "aarch64": "arm64",
            "arm64": "arm64",
            "armv7l": "arm",
            "armv6l": "arm",
        }.get(machine, machine)

    def list_managed(self) -> list[Any]:
        return self._docker().containers.list(all=True, filters={"label": f"{LABEL_MANAGED}=true"})

    def prune_managed(self, grace_seconds: int = 600) -> int:
        """回收已退出/死亡的受管组件容器（超过宽限期）；跳过无 componentId 的容器（如 updater）。"""
        import datetime as _dt
        removed = 0
        now = _dt.datetime.now(_dt.timezone.utc)
        for c in self.list_managed():
            try:
                c.reload()
                labels = c.labels or {}
                if not labels.get(LABEL_COMPONENT):
                    continue
                if c.status not in ("exited", "dead", "created"):
                    continue
                created = c.attrs.get("Created")
                if created:
                    try:
                        ts = _dt.datetime.fromisoformat(created.replace("Z", "+00:00"))
                        if (now - ts).total_seconds() < grace_seconds:
                            continue
                    except Exception:  # noqa: BLE001
                        pass
                c.remove(force=True)
                removed += 1
            except Exception as ex:  # noqa: BLE001
                logger.warning("[NODE DOCKER] prune failed container=%s: %s", getattr(c, "id", "?"), ex)
        if removed:
            logger.info("[NODE DOCKER] pruned %d stale managed container(s)", removed)
        return removed

    # ---------- 文件传输（浏览器本地 ↔ 容器，基于 Docker Archive API） ----------

    _FILE_CHUNK = 256 * 1024

    def list_dir(self, component_id: str, path: str) -> dict[str, Any] | None:
        """列出容器内目录（基于 exec ls）。"""
        container = self._find(component_id)
        if container is None:
            return None
        target = path or "/"
        code, out = container.exec_run(
            ["/bin/sh", "-c", f"ls -la --time-style=+%s {shlex.quote(target)} 2>&1"])
        text = out.decode(errors="replace")
        if code != 0:
            return {"path": target, "entries": [], "error": text.strip()[:500]}
        entries: list[dict[str, Any]] = []
        for line in text.splitlines():
            parts = line.split(None, 6)
            if len(parts) < 7 or line.startswith("total"):
                continue
            mode, _links, _owner, _group, size, mtime, name = parts
            if name in (".", ".."):
                continue
            if " -> " in name:
                name = name.split(" -> ")[0]
            entries.append({
                "name": name,
                "dir": mode.startswith("d"),
                "size": int(size) if size.isdigit() else 0,
                "mtime": int(mtime) if mtime.isdigit() else 0,
            })
        return {"path": target, "entries": entries}

    def file_upload_begin(self, session: str, name: str, size: int) -> None:
        """开启上传会话，数据暂存节点临时文件。"""
        fd, tmp = tempfile.mkstemp(prefix="maas-upload-", suffix=".bin")
        os.close(fd)
        self._file_sessions[session] = {
            "kind": "upload", "tmp": tmp, "name": name, "size": size, "received": 0,
        }

    def file_upload_chunk(self, session: str, data_b64: str) -> int:
        """追加一个分块，返回累计字节数。"""
        s = self._file_sessions.get(session)
        if s is None or s.get("kind") != "upload":
            raise RuntimeError("上传会话不存在")
        raw = base64.b64decode(data_b64)
        with open(s["tmp"], "ab") as f:
            f.write(raw)
        s["received"] += len(raw)
        return s["received"]

    def file_upload_end(self, component_id: str, session: str, dest_path: str) -> dict[str, Any]:
        """将临时文件通过 put_archive 写入容器。"""
        s = self._file_sessions.get(session)
        if s is None or s.get("kind") != "upload":
            raise RuntimeError("上传会话不存在")
        container = self._find(component_id)
        if container is None:
            raise RuntimeError("容器不存在")
        dest = dest_path.rstrip("/") or "/"
        parent = os.path.dirname(dest) or "/"
        filename = os.path.basename(dest)
        container.exec_run(["/bin/sh", "-c", f"mkdir -p {shlex.quote(parent)}"])
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode="w") as tar:
            tar.add(s["tmp"], arcname=filename)
        container.put_archive(parent, buf.getvalue())
        sha = hashlib.sha256()
        with open(s["tmp"], "rb") as f:
            for block in iter(lambda: f.read(1024 * 1024), b""):
                sha.update(block)
        info = {"path": dest, "bytes": s["received"], "sha256": sha.hexdigest()}
        self.file_session_close(session)
        return info

    def file_download_begin(self, component_id: str, session: str, path: str) -> dict[str, Any]:
        """通过 get_archive 读取容器文件到节点临时文件。"""
        container = self._find(component_id)
        if container is None:
            raise RuntimeError("容器不存在")
        stream, stat = container.get_archive(path)
        data = b"".join(stream)
        name = os.path.basename(path.rstrip("/")) or "file"
        fd, tmp = tempfile.mkstemp(prefix="maas-download-", suffix=".bin")
        os.close(fd)
        raw = data
        if stat.get("name", "").endswith("/") or (data[:262] and tarfile.is_tarfile(io.BytesIO(data))):
            try:
                with tarfile.open(fileobj=io.BytesIO(data)) as tar:
                    member = next((m for m in tar.getmembers() if m.isfile()), None)
                    if member is None:
                        raise RuntimeError("不是普通文件")
                    name = os.path.basename(member.name) or name
                    f = tar.extractfile(member)
                    raw = f.read() if f else b""
            except tarfile.TarError as ex:
                raise RuntimeError(f"无法解析归档: {ex}") from ex
        with open(tmp, "wb") as f:
            f.write(raw)
        sha = hashlib.sha256(raw).hexdigest()
        self._file_sessions[session] = {
            "kind": "download", "tmp": tmp, "name": name, "size": len(raw), "sha256": sha,
        }
        return {"name": name, "size": len(raw), "sha256": sha}

    def file_download_chunk(self, session: str, offset: int, size: int) -> dict[str, Any]:
        """读取下载分块（base64）。"""
        s = self._file_sessions.get(session)
        if s is None or s.get("kind") != "download":
            raise RuntimeError("下载会话不存在")
        with open(s["tmp"], "rb") as f:
            f.seek(offset)
            raw = f.read(size)
        eof = offset + len(raw) >= s["size"]
        return {"data": base64.b64encode(raw).decode(), "eof": eof}

    def file_session_close(self, session: str) -> None:
        """清理会话临时文件。"""
        s = self._file_sessions.pop(session, None)
        if s and s.get("tmp"):
            try:
                os.remove(s["tmp"])
            except OSError:
                pass
