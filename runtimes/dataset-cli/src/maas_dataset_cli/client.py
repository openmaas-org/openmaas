# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""网关 API 客户端：登录、登记、直传（init/presign/complete/finalize）。"""

from __future__ import annotations

from typing import Any

import httpx


class GatewayError(RuntimeError):
    """网关业务错误（code != 0 或网络异常）。"""


class GatewayClient:
    """薄封装 MaaS 网关 REST API（Result<T> 解包）。"""

    def __init__(self, base_url: str, token: str = "", timeout: float = 30.0,
                 transport: httpx.BaseTransport | None = None) -> None:
        self._base = base_url.rstrip("/")
        self._token = token
        self._client = httpx.Client(timeout=timeout, transport=transport)

    def close(self) -> None:
        self._client.close()

    # ---- 认证 ----
    def login(self, username: str, password: str) -> str:
        """用户名密码登录，返回并保存 token。"""
        data = self._request("POST", "/api/v1/auth/token",
                             json={"username": username, "password": password})
        token = (data or {}).get("token") if isinstance(data, dict) else None
        if not token:
            raise GatewayError("登录失败：未返回 token")
        self._token = token
        return token

    # ---- 数据集 ----
    def register(self, name: str, origin: str = "local", modality: str = "text") -> dict:
        """登记数据集（origin=local 表示客户端直传）。"""
        return self._request("POST", "/api/v1/datasets",
                             json={"name": name, "origin": origin, "modality": modality})

    def find_dataset(self, name: str) -> dict | None:
        """按名精确查找数据集（分页首页）。"""
        data = self._request("GET", "/api/v1/datasets",
                             params={"keyword": name, "page": 1, "size": 50})
        records = (data or {}).get("items") or (data or {}).get("records") or []
        for row in records:
            if row.get("name") == name:
                return row
        return None

    # ---- 直传 ----
    def init_upload(self, dataset_id: str, path: str, size: int) -> dict:
        return self._request("POST", f"/api/v1/datasets/{dataset_id}/direct-uploads/init",
                             json={"path": path, "size": size})

    def presign_part(self, dataset_id: str, key: str, upload_id: str,
                     part_number: int) -> str:
        return self._request("GET", f"/api/v1/datasets/{dataset_id}/direct-uploads/presign",
                             params={"key": key, "uploadId": upload_id,
                                     "partNumber": part_number})

    def complete(self, dataset_id: str, key: str, upload_id: str,
                 parts: list[dict]) -> Any:
        return self._request("POST", f"/api/v1/datasets/{dataset_id}/direct-uploads/complete",
                             json={"key": key, "uploadId": upload_id, "parts": parts})

    def abort(self, dataset_id: str, key: str, upload_id: str) -> Any:
        return self._request("POST", f"/api/v1/datasets/{dataset_id}/direct-uploads/abort",
                             json={"key": key, "uploadId": upload_id})

    def finalize(self, dataset_id: str, entries: list[dict]) -> dict:
        return self._request("POST", f"/api/v1/datasets/{dataset_id}/direct-uploads/finalize",
                             json={"entries": entries})

    # ---- 内部 ----
    def _headers(self) -> dict:
        return {"Authorization": f"Bearer {self._token}"} if self._token else {}

    def _request(self, method: str, path: str, **kwargs: Any) -> Any:
        try:
            resp = self._client.request(method, self._base + path,
                                        headers=self._headers(), **kwargs)
        except httpx.HTTPError as ex:  # noqa: BLE001
            raise GatewayError(f"请求失败 {method} {path}: {ex}") from ex
        if resp.status_code >= 400:
            raise GatewayError(f"HTTP {resp.status_code} {method} {path}: {resp.text[:200]}")
        body = resp.json()
        if isinstance(body, dict) and "code" in body:
            if body.get("code") != 0:
                raise GatewayError(f"业务错误 code={body.get('code')}: {body.get('message')}")
            return body.get("data")
        return body
