# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""llama.cpp（GGUF）后端：启动 llama-server 子进程并转发 OpenAI Chat。"""

from __future__ import annotations

import json
import logging
import os
import subprocess
import time
import urllib.error
import urllib.request
from collections.abc import Iterator
from pathlib import Path
from typing import Any

from inference_worker.backends.base import (
    BackendUnavailable,
    GenerationResult,
    LoadRequest,
    StreamChunk,
)

logger = logging.getLogger(__name__)

# GGUF 量化优先级：优先 Q4_K_M（M0b 验收格式），其次 Q4_K_S/Q5_K_M。
_QUANT_PRIORITY = ("Q4_K_M", "Q4_K_S", "Q4_0", "Q5_K_M", "Q5_K_S", "F16", "BF16")


class LlamaCppBackend:
    """llama-server 子进程后端。

    - 平台 HTTP 仍由 inference-worker 提供（OpenAI 兼容 / healthz）；
    - 本后端只负责启动/停止 llama-server，并转发生成请求。
    """

    name = "llama-cpp"

    def __init__(self, binary: str | None = None, port: int | None = None,
                 ngl: int | None = None, startup_timeout_s: int | None = None) -> None:
        self._binary = binary or os.getenv("MAAS_LLAMACPP_BIN", "/app/llama-server")
        self._port = int(port or os.getenv("MAAS_LLAMACPP_PORT", "18011"))
        self._ngl = int(ngl if ngl is not None else os.getenv("MAAS_LLAMACPP_NGL", "999"))
        self._startup_timeout_s = int(
            startup_timeout_s if startup_timeout_s is not None
            else os.getenv("MAAS_LLAMACPP_STARTUP_TIMEOUT_S", "300"))
        self._proc: subprocess.Popen | None = None
        self._model_path: str | None = None
        self._model_id: str | None = None
        self._log_path = Path("/tmp/llama-server.log")

    def load(self, request: LoadRequest) -> None:
        if request.lora_local:
            raise BackendUnavailable("M0b llama.cpp 不支持 LoRA adapter（请使用 merged GGUF）")
        model_path = _select_gguf(request.base_local)
        if not Path(self._binary).exists():
            raise BackendUnavailable(f"llama-server not found: {self._binary}")
        cmd = [
            self._binary,
            "--model", model_path,
            "--host", "127.0.0.1",
            "--port", str(self._port),
            "--no-webui",
            "--jinja",
            "--n-gpu-layers", str(0 if request.device == "cpu" else self._ngl),
            "--parallel", "1",
        ]
        if request.max_model_len:
            cmd.extend(["--ctx-size", str(request.max_model_len)])
        logger.info("[LLAMACPP LOAD] model=%s device=%s port=%s cmd=%s",
                    model_path, request.device, self._port, " ".join(cmd))
        self._log_path.write_text("", encoding="utf-8")
        self._log = self._log_path.open("ab")
        self._proc = subprocess.Popen(
            cmd, stdout=self._log, stderr=subprocess.STDOUT, start_new_session=True)
        self._model_path = model_path
        self._model_id = Path(model_path).stem
        self._wait_ready()
        self._warmup()

    def generate(self, messages: list[dict[str, str]], *, model: str | None,
                 max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        payload = {
            "model": model or self._model_id,
            "messages": messages,
            "max_tokens": max_tokens,
            "temperature": temperature,
            "stream": False,
        }
        data = _post_json(f"http://127.0.0.1:{self._port}/v1/chat/completions", payload)
        choice = (data.get("choices") or [{}])[0]
        usage = data.get("usage") or {}
        return GenerationResult(
            text=(choice.get("message") or {}).get("content") or "",
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
            finish_reason=choice.get("finish_reason") or "stop",
        )

    def stream(self, messages: list[dict[str, str]], *, model: str | None,
               max_tokens: int, temperature: float = 0.7) -> Iterator[StreamChunk]:
        """通过 llama-server OpenAI SSE 逐 token 转发。"""
        payload = {
            "model": model or self._model_id,
            "messages": messages,
            "max_tokens": max_tokens,
            "temperature": temperature,
            "stream": True,
        }
        body = json.dumps(payload).encode("utf-8")
        request = urllib.request.Request(
            f"http://127.0.0.1:{self._port}/v1/chat/completions",
            data=body, headers={"Content-Type": "application/json"}, method="POST")
        try:
            with urllib.request.urlopen(request, timeout=300) as resp:
                finished = False
                for raw in resp:
                    line = raw.decode("utf-8", errors="replace").strip()
                    if not line.startswith("data:"):
                        continue
                    data = line[len("data:"):].strip()
                    if data == "[DONE]":
                        break
                    try:
                        event = json.loads(data)
                    except ValueError:
                        continue
                    choice = (event.get("choices") or [{}])[0]
                    delta = (choice.get("delta") or {}).get("content") or ""
                    finish = choice.get("finish_reason")
                    usage = event.get("usage") or {}
                    if delta or finish:
                        yield StreamChunk(
                            text=delta, finished=bool(finish), finish_reason=finish,
                            prompt_tokens=int(usage.get("prompt_tokens") or 0),
                            completion_tokens=int(usage.get("completion_tokens") or 0))
                    if finish:
                        finished = True
                        break
                if not finished:
                    yield StreamChunk(text="", finished=True, finish_reason="stop")
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace")[:500]
            raise BackendUnavailable(f"llama-server HTTP {exc.code}: {detail}") from exc
        except urllib.error.URLError as exc:
            raise BackendUnavailable(f"llama-server unreachable: {exc}") from exc

    def unload(self) -> None:
        proc = self._proc
        self._proc = None
        if proc is not None and proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait(timeout=5)
        log = getattr(self, "_log", None)
        if log is not None:
            log.close()
            self._log = None
        self._model_path = None
        self._model_id = None

    def loaded_adapters(self) -> list[dict[str, Any]]:
        return []

    def health(self) -> dict[str, Any]:
        return {
            "backend": self.name,
            "loaded": self._proc is not None and self._proc.poll() is None,
            "model": self._model_id,
            "endpoint": f"http://127.0.0.1:{self._port}/v1",
        }

    # ---------- 内部 ----------
    def _wait_ready(self) -> None:
        deadline = time.monotonic() + self._startup_timeout_s
        url = f"http://127.0.0.1:{self._port}/health"
        while time.monotonic() < deadline:
            proc = self._proc
            if proc is None or proc.poll() is not None:
                raise BackendUnavailable(
                    "llama-server exited during startup: " + _log_tail(self._log_path))
            try:
                with urllib.request.urlopen(url, timeout=2) as resp:
                    if resp.status == 200:
                        logger.info("[LLAMACPP READY] model=%s port=%s",
                                    self._model_id, self._port)
                        return
            except (urllib.error.URLError, TimeoutError, OSError):
                pass
            time.sleep(1)
        self.unload()
        raise BackendUnavailable(
            f"llama-server startup timeout after {self._startup_timeout_s}s: "
            + _log_tail(self._log_path))

    def _warmup(self) -> None:
        """加载后执行一次最小生成，提前触发图编译/缓存并观测首 token 延迟。"""
        started = time.perf_counter()
        iterator = None
        try:
            iterator = self.stream(
                [{"role": "user", "content": "ping"}],
                model=self._model_id, max_tokens=1, temperature=0.0)
            next(iterator, None)
            logger.info("[LLAMACPP WARMUP] firstTokenMs=%.1f model=%s",
                        (time.perf_counter() - started) * 1000, self._model_id)
        except Exception as exc:  # noqa: BLE001 - 预热失败不阻断加载
            logger.warning("[LLAMACPP WARMUP] skipped after %.1fms: %s",
                           (time.perf_counter() - started) * 1000, exc)
        finally:
            if iterator is not None:
                try:
                    iterator.close()
                except Exception:  # noqa: BLE001
                    pass


def _select_gguf(path: str) -> str:
    """选择 GGUF 文件：单文件直接使用；目录按量化优先级选择。"""
    local = Path(path)
    if local.is_file():
        if local.suffix.lower() != ".gguf":
            raise BackendUnavailable(f"not a GGUF file: {path}")
        return str(local)
    if not local.is_dir():
        raise BackendUnavailable(f"GGUF path not found: {path}")
    files = [p for p in local.rglob("*.gguf") if "mmproj" not in p.name.lower()]
    if not files:
        raise BackendUnavailable(f"no GGUF file under: {path}")
    for quant in _QUANT_PRIORITY:
        for file in files:
            if quant.lower() in file.name.lower():
                return str(file)
    return str(sorted(files)[0])


def _post_json(url: str, payload: dict[str, Any]) -> dict[str, Any]:
    body = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        url, data=body, headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=300) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")[:500]
        raise BackendUnavailable(f"llama-server HTTP {exc.code}: {detail}") from exc
    except urllib.error.URLError as exc:
        raise BackendUnavailable(f"llama-server unreachable: {exc}") from exc


def _log_tail(path: Path, lines: int = 20) -> str:
    try:
        content = path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return ""
    return " | ".join(content[-lines:])
