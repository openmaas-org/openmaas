/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.node.domain.entity.NodeCommand;
import com.maas.node.domain.port.NodeCommandPort;
import com.maas.node.domain.repository.NodeCommandRepository;
import com.maas.node.domain.repository.NodeComponentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.Map;

/**
 * 节点指令服务：落库 + 下发 + 回写状态。
 *
 * <p>分层：app。</p>
 */
@Service
public class NodeCommandService {

    private static final Logger log = LoggerFactory.getLogger(NodeCommandService.class);

    /** 等待结果的挂起请求（commandId → future）。 */
    private final Map<String, CompletableFuture<WsPayloads.NodeCmdResult>> pending =
            new ConcurrentHashMap<>();

    private final NodeCommandRepository repository;
    private final NodeComponentRepository componentRepository;
    private final NodeCommandPort commandPort;
    private final ObjectMapper objectMapper;

    public NodeCommandService(NodeCommandRepository repository,
                              NodeComponentRepository componentRepository,
                              NodeCommandPort commandPort, ObjectMapper objectMapper) {
        this.repository = repository;
        this.componentRepository = componentRepository;
        this.commandPort = commandPort;
        this.objectMapper = objectMapper;
    }

    /**
     * 记录并下发指令。
     *
     * @param tenantId   租户
     * @param nodeId     目标节点
     * @param payload    NODE_CMD 负载（含 commandId）
     * @param requestedBy 发起人
     * @return 是否已下发（节点在线）
     */
    public boolean recordAndSend(long tenantId, String nodeId, WsPayloads.NodeCmd payload,
                                 String requestedBy) {
        NodeCommand command = new NodeCommand();
        command.setTenantId(tenantId);
        command.setCommandId(payload.commandId());
        command.setNodeId(nodeId);
        command.setComponentId(payload.componentId());
        command.setCommand(payload.command());
        command.setStatus("pending");
        command.setPayloadJson(toJson(payload));
        command.setRequestedBy(requestedBy);
        repository.save(command);
        boolean sent = commandPort.send(tenantId, nodeId, payload);
        repository.updateStatus(payload.commandId(), sent ? "sent" : "timeout", null);
        if (!sent) {
            log.warn("[NODE CMD] node offline, command marked timeout nodeId={} commandId={}",
                    nodeId, payload.commandId());
        }
        return sent;
    }

    /**
     * 仅下发不落库（用于高频/大负载指令，如文件分块）。须自行调用 expectResult 等待结果。
     *
     * @param tenantId 租户
     * @param nodeId   目标节点
     * @param payload  NODE_CMD 负载
     * @return 是否已下发（节点在线）
     */
    public boolean sendEphemeral(long tenantId, String nodeId, WsPayloads.NodeCmd payload) {
        return commandPort.send(tenantId, nodeId, payload);
    }

    /** 处理 NODE_CMD_ACK。 */
    public void onAck(WsPayloads.NodeCmdAck ack) {
        repository.updateStatus(ack.commandId(), ack.accepted() ? "acked" : "failed",
                ack.reason() == null ? null : "{\"reason\":\"" + ack.reason() + "\"}");
    }

    /** 处理 NODE_CMD_RESULT。 */
    public void onResult(WsPayloads.NodeCmdResult result) {
        repository.updateStatus(result.commandId(), result.ok() ? "succeeded" : "failed",
                toJson(result));
        if (!result.ok() && result.componentId() != null) {
            componentRepository.findByComponentId(result.componentId()).ifPresent(component -> {
                component.setStatus("failed");
                component.setErrorMessage(result.message() == null ? "指令执行失败" : result.message());
                componentRepository.update(component);
            });
        }
        CompletableFuture<WsPayloads.NodeCmdResult> future = pending.remove(result.commandId());
        if (future != null) {
            future.complete(result);
        }
    }

    /** 注册等待某指令的结果（须在 recordAndSend 之前调用）。 */
    public CompletableFuture<WsPayloads.NodeCmdResult> expectResult(String commandId) {
        CompletableFuture<WsPayloads.NodeCmdResult> future = new CompletableFuture<>();
        pending.put(commandId, future);
        return future;
    }

    /** 等待指令结果，超时返回 null。 */
    public WsPayloads.NodeCmdResult awaitResult(String commandId, long timeoutMs) {
        CompletableFuture<WsPayloads.NodeCmdResult> future = pending.get(commandId);
        if (future == null) {
            return null;
        }
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            pending.remove(commandId);
            log.warn("[NODE CMD] await result timeout commandId={}", commandId);
            return null;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return null;
        }
    }
}
