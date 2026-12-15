# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""自更新 helper：替换父容器（node-agent）为新镜像，保留环境/挂载/设备/网络。

由 node-agent 在收到 update_agent 指令时以新镜像拉起（一次性容器）。
"""

from __future__ import annotations

import logging
import os
import time

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s self-update %(message)s")
logger = logging.getLogger("node_agent.self_update")


def _env_list_to_map(values: list[str]) -> dict[str, str]:
    result: dict[str, str] = {}
    for item in values or []:
        if "=" in item:
            key, value = item.split("=", 1)
            result[key] = value
    return result


def _binds_to_volumes(binds: list[str]) -> dict[str, dict[str, str]]:
    volumes: dict[str, dict[str, str]] = {}
    for bind in binds or []:
        parts = bind.split(":")
        if len(parts) >= 2:
            volumes[parts[0]] = {"bind": parts[1], "mode": parts[2] if len(parts) > 2 else "rw"}
    return volumes


def main() -> None:
    import docker  # noqa: PLC0415

    image = os.environ.get("MAAS_TARGET_IMAGE")
    parent_name = os.environ.get("MAAS_PARENT_CONTAINER", "maas-node-agent")
    if not image:
        logger.error("MAAS_TARGET_IMAGE 未设置")
        return
    client = docker.from_env()
    parent = client.containers.get(parent_name)
    logger.info("waiting parent %s to stop", parent_name)
    for _ in range(60):
        parent.reload()
        if parent.status != "running":
            break
        time.sleep(1)
    if parent.status == "running":
        logger.warning("parent still running, force stop")
        parent.stop(timeout=10)
    attrs = parent.attrs
    config = attrs.get("Config", {})
    host = attrs.get("HostConfig", {})
    old_image = config.get("Image") or attrs.get("Image")
    original_environment = _env_list_to_map(config.get("Env", []))
    environment = dict(original_environment)
    # 使新容器反映新镜像与版本，并重新探测摘要
    environment["MAAS_AGENT_IMAGE"] = image
    image_ref = image.split("@", 1)[0]
    tag = image_ref.split(":")[-1] if ":" in image_ref.split("/")[-1] else environment.get("MAAS_AGENT_VERSION", "")
    if tag:
        environment["MAAS_AGENT_VERSION"] = tag
    environment.pop("MAAS_AGENT_IMAGE_DIGEST", None)
    volumes = _binds_to_volumes(host.get("Binds", []))
    network = host.get("NetworkMode")
    parent.remove(force=True)
    run_kwargs = {
        "name": parent_name,
        "detach": True,
        "environment": environment,
        "volumes": volumes,
        "restart_policy": {"Name": "unless-stopped"},
        "labels": config.get("Labels") or {},
    }
    if host.get("GroupAdd"):
        run_kwargs["group_add"] = host["GroupAdd"]
    if host.get("Devices"):
        run_kwargs["devices"] = [d.get("PathOnHost") + ":" + d.get("PathInContainer") + ":"
                                 + (d.get("CgroupPermissions") or "rwm") for d in host["Devices"]]
    if host.get("DeviceRequests"):
        run_kwargs["device_requests"] = host["DeviceRequests"]
    if network and network not in ("default", "bridge"):
        run_kwargs["network"] = network
    logger.info("starting new container %s with image %s", parent_name, image)
    try:
        new_container = client.containers.run(image, **run_kwargs)
        time.sleep(5)
        new_container.reload()
        if new_container.status not in ("running", "created"):
            raise RuntimeError(f"new agent exited: {new_container.status}")
        logger.info("self-update done")
    except Exception as ex:  # noqa: BLE001 - 新容器失败时回滚旧镜像
        logger.exception("new agent start failed, rollback to %s", old_image)
        try:
            client.containers.get(parent_name).remove(force=True)
        except Exception:  # noqa: BLE001 - 容器可能未创建
            pass
        if not old_image:
            logger.error("old image unknown; rollback skipped")
            raise
        rollback_kwargs = dict(run_kwargs)
        rollback_kwargs["environment"] = original_environment
        client.containers.run(old_image, **rollback_kwargs)
        logger.error("rollback completed with old image %s: %s", old_image, ex)


if __name__ == "__main__":
    main()
