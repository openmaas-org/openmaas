# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ONNX 深度校验子进程入口。

在**独立进程**中加载并 `onnx.checker.check_model`，由父进程以 rlimit（内存/CPU）+ 超时约束，
避免特殊 ONNX 图导致主进程内存/CPU 失控且不可中断。

用法：``python -m model_scanner.onnx_probe <path>``
输出：stdout 单行 JSON ``{"ok": bool, "error": str|null}``；退出码 0=通过。
"""

from __future__ import annotations

import json
import os
import sys


def _apply_limits() -> None:
    """子进程内设置 rlimit（内存/CPU），避免父进程 preexec_fn 的多线程不安全。"""
    try:
        import resource

        mem_mb = int(os.environ.get("MAAS_ONNX_MEM_MB", "0") or 0)
        cpu_s = int(os.environ.get("MAAS_ONNX_CPU_S", "0") or 0)
        if mem_mb > 0:
            n = mem_mb * 1024 * 1024
            resource.setrlimit(resource.RLIMIT_AS, (n, n))
        if cpu_s > 0:
            resource.setrlimit(resource.RLIMIT_CPU, (cpu_s, cpu_s))
    except Exception:  # noqa: BLE001
        pass


def main() -> int:
    """执行校验并打印 JSON 结果（phase=load/check 便于父进程分级）。"""
    _apply_limits()
    path = sys.argv[1]
    try:
        import onnx  # type: ignore
    except Exception as ex:  # noqa: BLE001 - 未安装则视为工具不可用
        sys.stdout.write(json.dumps({"ok": False, "phase": "unavailable",
                                     "error": f"{type(ex).__name__}: {ex}"}, ensure_ascii=False))
        return 1
    try:
        # load_external_data=False：不把权重读入内存；仅解析图结构
        model = onnx.load(path, load_external_data=False)
    except Exception as ex:  # noqa: BLE001 - 解析/外部数据缺失 → 真实结构错误
        sys.stdout.write(json.dumps({"ok": False, "phase": "load",
                                     "error": f"{type(ex).__name__}: {ex}"}, ensure_ascii=False))
        return 1
    try:
        onnx.checker.check_model(model, full_check=False)
    except Exception as ex:  # noqa: BLE001 - 图/算子/opset 校验
        sys.stdout.write(json.dumps({"ok": False, "phase": "check",
                                     "error": f"{type(ex).__name__}: {ex}"}, ensure_ascii=False))
        return 1
    sys.stdout.write(json.dumps({"ok": True, "phase": "check", "error": None}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
