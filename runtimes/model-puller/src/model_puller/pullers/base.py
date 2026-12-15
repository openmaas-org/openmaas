# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型源抽象：列表、解析版本、可断点下载。"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Awaitable, Callable, Optional, Protocol


@dataclass(frozen=True)
class RemoteFile:
    """远端文件元数据。"""

    path: str                    # 仓库内相对路径
    size: int                    # 字节数
    sha256: Optional[str]        # LFS 文件的 sha256（git oid）；非 LFS 为 None
    is_lfs: bool = False


# 分块回调：参数为本次新增字节数
ChunkCallback = Callable[[int], Awaitable[None]]


def apply_patterns(files: list["RemoteFile"], patterns: Optional[list[str]],
                   exclude_patterns: Optional[list[str]]) -> list["RemoteFile"]:
    """统一通配过滤：include（空=全部、隐藏文件除外）+ exclude。"""
    import fnmatch

    result = files
    if patterns:
        result = [f for f in result if any(fnmatch.fnmatch(f.path, p) for p in patterns)]
    else:
        result = [f for f in result if not f.path.startswith(".")]
    if exclude_patterns:
        result = [f for f in result
                  if not any(fnmatch.fnmatch(f.path, p) for p in exclude_patterns)]
    return result


class HubError(RuntimeError):
    """平台无关的模型源错误基类。"""


class RepoNotFound(HubError):
    """仓库或文件不存在。"""


class AuthFailed(HubError):
    """鉴权失败（token 缺失/无效/无权限）。"""


class NetworkError(HubError):
    """网络异常（超时/连接失败/服务不可用，可重试）。"""


class ChecksumError(HubError):
    """下载文件校验和不匹配。"""


class SourceUnavailable(HubError):
    """来源客户端不可用（如未安装 modelscope）。"""


class ModelSource(Protocol):
    """模型源接口（HuggingFace / ModelScope）。"""

    async def resolve_revision(self, repo_id: str, revision: Optional[str]) -> str:
        """解析实际使用的版本/commit。"""
        ...

    async def list_files(self, repo_id: str, revision: Optional[str],
                         patterns: Optional[list[str]] = None,
                         exclude_patterns: Optional[list[str]] = None) -> list[RemoteFile]:
        """列出（并按通配过滤）文件；`patterns` 为空表示全部，`exclude_patterns` 为排除。"""
        ...

    async def download_file(self, repo_id: str, revision: Optional[str], remote: RemoteFile,
                            dest: Path, offset: int, on_chunk: ChunkCallback) -> int:
        """从 offset 续传下载到 dest，返回写入后的总字节数。"""
        ...
