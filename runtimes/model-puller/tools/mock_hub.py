# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""本地 mock hub：不依赖 Java 即可验证 puller 的 WS + 下载 + 上传链路。

用法：python tools/mock_hub.py [--port 0] [--repo hf-internal-testing/tiny-random-LlamaForCausalLM]
端口 0 表示自动分配。
"""

from __future__ import annotations

import argparse
import asyncio
import json
import time
import uuid

import websockets

NODE_ID = "puller-mock"
TASK_ID = "mock-task-1"


def envelope(msg_type: str, **kw) -> str:
    """构造协议信封。"""
    base = {"type": msg_type, "msgId": str(uuid.uuid4()), "runtimeType": "model-puller",
            "nodeId": NODE_ID, "tenantId": 0, "timestamp": int(time.time() * 1000)}
    base.update(kw)
    return json.dumps(base, ensure_ascii=False)


def pull_spec(repo: str) -> dict:
    """构造 pullSpec（严格 6 键）。"""
    return {"source": "hf", "repoId": repo, "revision": "main", "files": None,
            "targetUri": "s3://maas-models/base-models/tenant-0/9001/main/", "secretRef": None}


async def handler(ws) -> None:
    """单连接处理：AUTH → AUTH_ACK → (NODE_REGISTER) → TASK_ASSIGN → 打印回执。"""
    async for raw in ws:
        msg = json.loads(raw)
        print("<<", msg["type"], json.dumps(msg.get("payload"), ensure_ascii=False))
        if msg["type"] == "AUTH":
            await ws.send(envelope("AUTH_ACK", payload={"ok": True, "heartbeatIntervalSeconds": 30}))
        elif msg["type"] == "NODE_REGISTER":
            await ws.send(envelope("TASK_ASSIGN", taskId=TASK_ID, payload={
                "component": "model-puller", "timeoutSeconds": 3600,
                "spec": pull_spec(ARGS.repo)}))
        elif msg["type"] in ("TASK_RESULT", "TASK_ERROR"):
            print("=== terminal:", msg["type"])
            await ws.close()


async def serve(port: int) -> None:
    """启动 mock hub 并常驻。"""
    async with websockets.serve(handler, "0.0.0.0", port) as server:
        actual = server.sockets[0].getsockname()[1]
        print(f"mock hub on ws://localhost:{actual} (repo={ARGS.repo})")
        await asyncio.Future()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=0, help="监听端口，0=自动分配")
    parser.add_argument("--repo", default="hf-internal-testing/tiny-random-LlamaForCausalLM")
    ARGS = parser.parse_args()
    asyncio.run(serve(ARGS.port))
