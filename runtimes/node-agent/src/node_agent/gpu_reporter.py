# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""GPU 上报（合并原 gpu-agent）：经 /ws/gpu 向 scheduler 发送 GPU_REGISTER/GPU_REPORT。

复用 collector 的 GPU 采集（NVIDIA/AMD），保持「GPU 资源」页数据链路不变。
"""

from __future__ import annotations

import logging
import os
import signal as _signal
from typing import Any

from maas_runtime.protocol import MessageType

from node_agent import collector
from node_agent.settings import NodeAgentSettings

logger = logging.getLogger(__name__)


def build_gpu_register(env: dict[str, Any]) -> dict[str, Any]:
    """由环境快照构造 GPU_REGISTER 负载。"""
    gpus = [{
        "deviceIndex": g["index"],
        "vendor": g["vendor"],
        "arch": None,
        "vramTotalBytes": g.get("memoryTotalBytes"),
        "uuid": g.get("uuid"),
    } for g in env.get("gpus", [])]
    return {"hostname": env.get("_hostname"), "ipAddress": env.get("_ipAddress"),
            "rocmVersion": env.get("rocmVersion"), "gpus": gpus}


def merge_container_pids(reports: list[dict[str, Any]],
                         container_info: list[tuple[str, int, list[int]]]) -> None:
    """把 GPU 容器 PID 合并到对应卡报告的 containers（就地修改）。"""
    by_index = {r.get("deviceIndex"): r for r in reports}
    for comp, idx, pids in container_info or []:
        if not pids:
            continue
        target = by_index.get(idx)
        if target is None:
            continue
        target.setdefault("containers", []).append({
            "name": comp, "pids": [int(p) for p in pids],
            "vramUsedBytes": None, "taskId": comp, "runtimeType": None})


def build_gpu_report(env: dict[str, Any], seq: int | None = None,
                     container_info: list[tuple[str, int, list[int]]] | None = None) -> dict[str, Any]:
    """由环境快照构造 GPU_REPORT 负载（含增量可选字段）。"""
    reports = []
    for g in env.get("gpus", []):
        total = g.get("memoryTotalBytes") or 0
        used = g.get("memoryUsedBytes") or 0
        util = g.get("utilPercent")
        mem_util = (round(used * 100.0 / total, 2) if total > 0 else None)
        reports.append({
            "deviceIndex": g["index"],
            "vramTotalBytes": total,
            "vramUsedBytes": used,
            "vramFreeBytes": max(0, total - used),
            "utilPercent": int(util) if util is not None else None,
            "tempC": int(g["tempC"]) if g.get("tempC") is not None else None,
            "powerW": int(g["powerW"]) if g.get("powerW") is not None else None,
            "state": "active",
            "containers": ([{"name": "gpu-processes", "pids": [int(p) for p in g.get("pids", [])],
                             "vramUsedBytes": None, "taskId": None, "runtimeType": None}]
                           if g.get("pids") else []),
            # ---- 增量（可选）----
            "uuid": g.get("uuid"),
            "vendor": g.get("vendor"),
            "memoryUtilization": mem_util,
            "gpuUtilization": util,
            "temperatureCelsius": g.get("tempC"),
            "powerWatts": g.get("powerW"),
            "health": "healthy" if total > 0 else "unknown",
        })
    merge_container_pids(reports, container_info or [])
    payload = {"hostname": env.get("_hostname"), "ipAddress": env.get("_ipAddress"), "gpus": reports}
    if seq is not None:
        payload["seq"] = int(seq)
    return payload


def _device_index(env: list[str], devices: list[str]) -> int:
    """由容器 env(HIP/CUDA_VISIBLE_DEVICES) 或 /dev/dri/renderD* 推断卡序号。"""
    for e in env or []:
        if e.startswith("HIP_VISIBLE_DEVICES=") or e.startswith("CUDA_VISIBLE_DEVICES="):
            val = e.split("=", 1)[1].split(",")[0].strip()
            if val.isdigit():
                return int(val)
    for p in devices or []:
        if p.startswith("/dev/dri/renderD"):
            try:
                return max(0, (int(p.replace("/dev/dri/renderD", "")) - 128) // 2)
            except ValueError:
                pass
    return 0


def _container_pids(container: Any) -> list[int]:
    """读取容器内 PID（/proc 下数字目录），不依赖容器内 ps/pgrep。"""
    try:
        res = container.exec_run(["/bin/sh", "-c", "ls /proc | grep -E '^[0-9]+$'"])
        out = res.output
        if isinstance(out, tuple):
            out = out[0]
        text = (out or b"").decode("utf-8", "ignore")
        return [int(x) for x in text.split() if x.isdigit()]
    except Exception:  # noqa: BLE001
        return []


class GpuReporterHandler:
    """GPU 上报处理器（连接 /ws/gpu，运行时类型 gpu-agent）。"""

    def __init__(self, settings: NodeAgentSettings, docker_manager: Any = None) -> None:
        self._settings = settings
        self._docker = docker_manager
        self._seq = 0
        # 未确认的 GPU_REPORT（seq → payload），收到 ACK 清除；有界
        self._pending: dict[int, dict[str, Any]] = {}
        self._pending_order: list[int] = []
        self._max_pending = 300

    # RuntimeTaskHandler 契约（不接任务）
    async def on_assign(self, ctx: Any) -> None:  # noqa: ANN401
        pass

    async def on_cancel(self, task_id: str, reason: str) -> None:
        pass

    def running_tasks(self) -> list[Any]:
        return []

    async def on_registered(self, connector: Any) -> None:
        env = self._env()
        await connector.send(MessageType.GPU_REGISTER, payload=build_gpu_register(env))
        # 重连后补发未确认的上报（历史连续性）
        for seq in list(self._pending_order):
            payload = self._pending.get(seq)
            if payload is not None:
                await connector.send(MessageType.GPU_REPORT, payload=payload)
        logger.info("[NODE GPU REGISTER] nodeId=%s gpus=%s pending=%s",
                    connector._config.node_id, len(env.get("gpus", [])), len(self._pending))

    async def on_heartbeat_tick(self, connector: Any) -> None:
        env = self._env()
        self._seq += 1
        payload = build_gpu_report(env, self._seq, self._gpu_containers())
        self._remember(self._seq, payload)
        await connector.send(MessageType.GPU_REPORT, payload=payload)

    async def on_gpu_report_ack(self, seq: int) -> None:
        """确认已入库：清除对应缓冲。"""
        if self._pending.pop(seq, None) is not None:
            try:
                self._pending_order.remove(seq)
            except ValueError:
                pass

    def _remember(self, seq: int, payload: dict[str, Any]) -> None:
        self._pending[seq] = payload
        self._pending_order.append(seq)
        while len(self._pending_order) > self._max_pending:
            old = self._pending_order.pop(0)
            self._pending.pop(old, None)

    async def on_gpu_kill(self, payload: dict[str, Any], connector: Any) -> None:
        """终止指定 GPU 上的进程（校验 pid>1；signal 默认 TERM，可 KILL）。"""
        command_id = payload.get("commandId")
        sig_name = (payload.get("signal") or "TERM").upper()
        sig = _signal.SIGKILL if sig_name == "KILL" else _signal.SIGTERM
        killed: list[int] = []
        errors: list[str] = []
        owned = self._gpu_containers()
        for raw in payload.get("pids", []):
            try:
                pid = int(raw)
            except (TypeError, ValueError):
                errors.append(f"bad pid {raw}")
                continue
            if pid <= 1:
                errors.append(f"refuse pid {pid}")
                continue
            comp = next((c for c, _idx, pids in owned if pid in pids), None)
            if comp is not None and self._docker is not None:
                res = self._docker.exec_once(comp, f"kill -{sig_name} {pid}")
                if res and res.get("exitCode") == 0:
                    killed.append(pid)
                else:
                    errors.append(f"{pid}: kill in {comp} failed")
                continue
            try:
                os.kill(pid, sig)
                killed.append(pid)
            except ProcessLookupError:
                errors.append(f"{pid} not found")
            except Exception as ex:  # noqa: BLE001
                errors.append(f"{pid}: {ex}")
        ok = not errors
        message = f"killed={killed} errors={errors}"
        logger.warning("[NODE GPU KILL] commandId=%s signal=%s %s", command_id, sig_name, message)
        try:
            from maas_runtime.protocol import WsPayloads
            result = WsPayloads.GpuKillResult(commandId=command_id, ok=ok, message=message)
            await connector.send(MessageType.GPU_KILL_RESULT, payload=result.model_dump())
        except Exception as ex:  # noqa: BLE001
            logger.warning("[NODE GPU KILL] report result failed: %s", ex)

    def _gpu_containers(self) -> list[tuple[str, int, list[int]]]:
        """枚举受管 GPU 容器的容器内 PID：[(componentId, deviceIndex, pids)]。"""
        if self._docker is None:
            return []
        out: list[tuple[str, int, list[int]]] = []
        try:
            containers = self._docker.list_managed()
        except Exception:  # noqa: BLE001
            return []
        for c in containers:
            try:
                if getattr(c, "status", None) != "running":
                    continue
                attrs = c.attrs or {}
                hc = attrs.get("HostConfig", {}) or {}
                devices = [d.get("PathOnHost", "") for d in (hc.get("Devices") or [])]
                has_gpu = any(p in ("/dev/kfd", "/dev/dri") or p.startswith("/dev/dri/") for p in devices) \
                    or bool(hc.get("DeviceRequests"))
                if not has_gpu:
                    continue
                env = (attrs.get("Config", {}) or {}).get("Env", []) or []
                idx = _device_index(env, devices)
                pids = _container_pids(c)
                comp = (c.labels or {}).get("maas.component_id") or c.name
                out.append((comp, idx, pids))
            except Exception:  # noqa: BLE001
                continue
        return out

    def _env(self) -> dict[str, Any]:
        env = collector.collect_env(self._settings)
        env["_hostname"] = collector.hostname(self._settings)
        return env
