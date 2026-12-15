# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型运行时：Ollama 真实推理（含 HF safetensors→Ollama 导入）与 dry-run mock。"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import urllib.request
from pathlib import Path
from typing import Iterator, Protocol


class ChatRuntime(Protocol):
    """聊天运行时契约：加载模型（可带 LoRA 适配器）并按 OpenAI messages 生成。"""

    def load(self, model_dir: str, adapter_dir: str | None = None) -> None:
        ...

    def generate(self, messages: list[dict]) -> str:
        ...

    def stream(self, messages: list[dict]) -> Iterator[str]:
        ...

    def health(self) -> str:
        ...

    def unload(self) -> None:
        """释放模型驻留；无模型后端可为空实现。"""
        ...


_GGUF_QUANT_PRIORITY = ("q4_k_m", "q4_k_s", "q4_0", "q5_k_m", "q5_k_s", "f16", "bf16")


def select_gguf_file(model_dir: str) -> str | None:
    """在模型目录中选择 GGUF 文件；优先 Q4_K_M，忽略 mmproj 多模态投影文件。"""
    local = Path(model_dir)
    if not local.is_dir():
        return None
    files = sorted(
        p for p in local.rglob("*.gguf") if "mmproj" not in p.name.lower()
    )
    if not files:
        return None
    for quant in _GGUF_QUANT_PRIORITY:
        for file in files:
            if quant in file.name.lower():
                return str(file)
    return str(files[0])


def build_modelfile(base_ref: str, adapter_ref: str | None = None) -> str:
    """构造 Modelfile：有适配器时 `FROM base` + `ADAPTER adapter`。"""
    lines = [f"FROM {base_ref}"]
    if adapter_ref:
        lines.append(f"ADAPTER {adapter_ref}")
    return "\n".join(lines) + "\n"


class DryRunRuntime:
    """无 GPU/模型时的 mock 实现（本地开发/CI）。"""

    def load(self, model_dir: str, adapter_dir: str | None = None) -> None:
        self._model_dir = model_dir
        self._adapter_dir = adapter_dir

    @property
    def model_name(self) -> str:
        """dry-run 无真实模型。"""
        return "dry-run"

    def generate(self, messages: list[dict]) -> str:
        return "[dry-run] inference ok"

    def stream(self, messages: list[dict]) -> Iterator[str]:
        yield self.generate(messages)

    def loaded_size_mb(self) -> int | None:
        """dry-run 无驻留模型。"""
        return None

    def health(self) -> str:
        return "dry-run"

    def unload(self) -> None:
        """dry-run 无模型，无需卸载。"""
        return


class OllamaRuntime:
    """基于 Ollama 的真实推理。

    - 传入本地目录（HF safetensors / GGUF）→ 调用 Ollama `/api/create` 导入并转换（HF→GGUF）；
    - 传入 Ollama 标签或 s3:// → 使用默认标签 `ollama_model`。
    """

    def __init__(self, base_url: str, default_model: str, max_new_tokens: int = 128,
                 think: bool = False) -> None:
        self._base = base_url.rstrip("/")
        self._default_model = default_model
        self._max_new_tokens = max_new_tokens
        self._think = think
        self._model = default_model

    def load(self, model_dir: str, adapter_dir: str | None = None) -> None:
        if model_dir and os.path.isdir(model_dir):
            base_ref = model_dir
        elif model_dir and not model_dir.startswith("s3://"):
            base_ref = model_dir
        else:
            base_ref = self._default_model
        adapter_ref = adapter_dir if adapter_dir and os.path.isdir(adapter_dir) else None
        if adapter_ref:
            self._model = self._create_variant(base_ref, adapter_ref)
        elif os.path.isdir(base_ref):
            self._model = self._create_from_dir(base_ref)
        else:
            self._model = base_ref
        self._ensure_pulled(self._model)
        self._warmup()

    @property
    def model_name(self) -> str:
        """当前 endpoint 占用的 Ollama 模型名。"""
        return self._model

    def loaded_models(self) -> list[str]:
        """返回 Ollama 当前驻留模型名（/api/ps）。"""
        body = self._get_json("/api/ps")
        return [str(item.get("name") or item.get("model") or "").strip()
                for item in body.get("models", []) if item]

    def loaded_size_mb(self) -> int | None:
        """当前模型驻留大小（MiB），供租约释放观测。"""
        try:
            body = self._get_json("/api/ps")
            for item in body.get("models", []):
                name = str(item.get("name") or item.get("model") or "")
                if name == self._model or name.startswith(self._model + ":"):
                    size = item.get("size")
                    return int(size) // (1024 * 1024) if size else None
        except Exception:  # noqa: BLE001 - 观测失败不阻断释放
            return None
        return None

    def unload_model(self, name: str) -> None:
        """卸载指定 Ollama 模型。"""
        if not name:
            return
        self._request_json("/api/generate", {"model": name, "keep_alive": 0}, timeout=30)

    def generate(self, messages: list[dict]) -> str:
        response = self._post_json("/api/chat", {
            "model": self._model, "messages": messages, "stream": False,
            "think": self._think,
            "options": {"num_predict": self._max_new_tokens}})
        return response.get("message", {}).get("content", "")

    def stream(self, messages: list[dict]) -> Iterator[str]:
        """流式生成：读取 Ollama NDJSON，逐段产出 content。"""
        request = urllib.request.Request(
            self._base + "/api/chat",
            data=json.dumps({"model": self._model, "messages": messages,
                             "stream": True, "think": self._think,
                             "options": {"num_predict": self._max_new_tokens}},
                            ensure_ascii=False).encode("utf-8"),
            headers={"Content-Type": "application/json"}, method="POST")
        with urllib.request.urlopen(request, timeout=600) as resp:
            for raw in resp:
                line = raw.decode("utf-8").strip()
                if not line:
                    continue
                try:
                    payload = json.loads(line)
                except json.JSONDecodeError:
                    continue
                content = payload.get("message", {}).get("content", "")
                if content:
                    yield content

    def health(self) -> str:
        return f"real:ollama:{self._model}"

    def unload(self) -> None:
        """通知 Ollama 立即释放当前模型驻留。"""
        try:
            self._request_json("/api/generate", {
                "model": self._model, "keep_alive": 0}, timeout=30)
        except Exception:  # noqa: BLE001 - 卸载失败不阻断 endpoint 停止
            pass

    def _create_from_dir(self, model_dir: str) -> str:
        """用 Ollama CLI 导入本地目录（HF safetensors / GGUF），返回模型名。"""
        target = select_gguf_file(model_dir) or model_dir
        work_dir = os.path.dirname(target) if os.path.isfile(target) else model_dir
        name = "maas-" + hashlib.sha1(model_dir.encode("utf-8")).hexdigest()[:16]
        self._create_model(name, work_dir, build_modelfile(target))
        return name

    def _create_variant(self, base_ref: str, adapter_ref: str) -> str:
        """基座 + LoRA 适配器（`ADAPTER`）创建模型，返回模型名。"""
        name = "maas-lora-" + hashlib.sha1(f"{base_ref}|{adapter_ref}".encode("utf-8")).hexdigest()[:16]
        self._create_model(name, adapter_ref, build_modelfile(base_ref, adapter_ref))
        return name

    def _create_model(self, name: str, work_dir: str, modelfile_content: str) -> None:
        if self._model_exists(name):
            return
        modelfile = os.path.join(work_dir, "Modelfile.maas")
        with open(modelfile, "w", encoding="utf-8") as handle:
            handle.write(modelfile_content)
        env = dict(os.environ, OLLAMA_HOST=self._base)
        proc = subprocess.run(
            ["ollama", "create", name, "-f", modelfile],
            env=env, capture_output=True, text=True, timeout=3600)
        if proc.returncode != 0:
            raise RuntimeError(f"ollama create failed: {(proc.stderr or proc.stdout).strip()}")

    def _model_exists(self, name: str) -> bool:
        names = [m.get("name", "") for m in self._get_json("/api/tags").get("models", [])]
        return any(n == name or n.startswith(name + ":") for n in names)

    def _ensure_pulled(self, tag: str) -> None:
        names = [m.get("name", "") for m in self._get_json("/api/tags").get("models", [])]
        if not any(n == tag or n.startswith(tag.split(":")[0] + ":") for n in names):
            self._post_json_long("/api/pull", {"name": tag, "stream": False})

    def _warmup(self) -> None:
        try:
            self._post_json("/api/chat", {
                "model": self._model, "messages": [{"role": "user", "content": "ping"}],
                "stream": False, "options": {"num_predict": 1}})
        except Exception:  # noqa: BLE001 - 预热失败不影响可用性
            pass

    def _get_json(self, path: str) -> dict:
        with urllib.request.urlopen(self._base + path, timeout=30) as resp:
            return json.load(resp)

    def _post_json(self, path: str, payload: dict) -> dict:
        return self._request_json(path, payload, timeout=600)

    def _post_json_long(self, path: str, payload: dict) -> dict:
        return self._request_json(path, payload, timeout=3600)

    def _request_json(self, path: str, payload: dict, timeout: int) -> dict:
        request = urllib.request.Request(
            self._base + path, data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"}, method="POST")
        with urllib.request.urlopen(request, timeout=timeout) as resp:
            body = resp.read()
            return json.loads(body) if body else {}


def build_runtime(mode: str, ollama_url: str, ollama_model: str,
                  max_new_tokens: int, think: bool = False) -> ChatRuntime:
    """按模式构造运行时。"""
    if mode == "dry_run":
        return DryRunRuntime()
    return OllamaRuntime(ollama_url, ollama_model, max_new_tokens, think)
