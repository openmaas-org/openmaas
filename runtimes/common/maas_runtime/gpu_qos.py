"""兼容导出：旧 GPU QoS 调用统一走 maas_runtime.qos。"""

from maas_runtime.qos import QosClient as GpuQosClient
from maas_runtime.qos import QosDemand as GpuQosDemand

__all__ = ["GpuQosClient", "GpuQosDemand"]
