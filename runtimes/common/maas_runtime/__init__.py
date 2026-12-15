# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""MaaS 运行时组件公共 SDK。"""

from maas_runtime.connector import RuntimeConnector, RuntimeTaskHandler, TaskContext
from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient, GpuLeaseError
from maas_runtime.protocol import (
    ErrorCode,
    MessageType,
    RuntimeType,
    WsEnvelope,
    WsPayloads,
    validate_message,
)

__all__ = [
    "ErrorCode",
    "GpuLease",
    "GpuLeaseClient",
    "GpuLeaseError",
    "MessageType",
    "RuntimeConnector",
    "RuntimeTaskHandler",
    "RuntimeType",
    "TaskContext",
    "WsEnvelope",
    "WsPayloads",
    "validate_message",
]

__version__ = "0.1.0"
