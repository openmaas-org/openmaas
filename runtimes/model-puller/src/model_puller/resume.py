# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""断点续传管理：由 targetUri 推导暂存目录与 .part 文件。"""

from __future__ import annotations

from pathlib import Path


class ResumeManager:
    """暂存目录：{staging_root}/{tenant}/{modelId}/{revision}/{HF 相对路径}.part。"""

    def __init__(self, staging_root: Path) -> None:
        self._root = staging_root

    def staging_dir(self, target_uri: str) -> Path:
        """由 targetUri 推导稳定暂存目录（取末 3 段：tenant-0/{id}/{rev}）。"""
        parts = target_uri.rstrip("/").split("/")[-3:]
        return self._root.joinpath(*parts)

    def upload_state_path(self, target_uri: str, remote_path: str) -> Path:
        """分片上传状态文件路径（中断续传）。"""
        return self.part_path(target_uri, remote_path).with_suffix(
            self.part_path(target_uri, remote_path).suffix + ".upload.json")

    def part_path(self, target_uri: str, remote_path: str) -> Path:
        """某远端文件对应的断点文件路径。"""
        return self.staging_dir(target_uri).joinpath(remote_path + ".part")

    @staticmethod
    def offset(part: Path) -> int:
        """已下载字节数；文件不存在返回 0。"""
        return part.stat().st_size if part.exists() else 0
