/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.app.service.NodeComponentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 容器交互式终端与文件传输：浏览器 ↔ node-service ↔ node-agent（轮询桥接）。
 *
 * <p>终端帧：{type:input,data} / {type:resize,rows,cols} / {type:close}；
 * 服务端：{type:ready} / {type:data,data} / {type:exit} / {type:error,message}。</p>
 * <p>文件帧：client {type:file_upload_start,path,name,size} / {type:file_upload_chunk,data} /
 * {type:file_upload_end} / {type:file_upload_cancel} / {type:file_download,path} / {type:file_list,path}；
 * server {type:file_progress,dir,received,total} / {type:file_chunk,data} /
 * {type:file_done,dir,name,size,sha256} / {type:file_error,message} / {type:file_list,path,entries}。</p>
 */
@Component
public class ContainerExecWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ContainerExecWebSocketHandler.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int FILE_CHUNK = 256 * 1024;
    private static final ScheduledExecutorService POLLER =
            Executors.newScheduledThreadPool(4, r -> {
                Thread t = new Thread(r, "container-exec");
                t.setDaemon(true);
                return t;
            });

    private final NodeComponentService componentService;
    private final Map<String, ScheduledFuture<?>> pollers = new ConcurrentHashMap<>();
    private final Map<String, Long> lastActivity = new ConcurrentHashMap<>();
    private final Map<String, Object> sendLocks = new ConcurrentHashMap<>();
    private final AtomicInteger active = new AtomicInteger();
    private final int maxSessions;
    private final long idleTimeoutMs;

    public ContainerExecWebSocketHandler(NodeComponentService componentService,
                                         @Value("${maas.node.exec.max-sessions:5}") int maxSessions,
                                         @Value("${maas.node.exec.idle-timeout-seconds:600}") long idleTimeoutSeconds) {
        this.componentService = componentService;
        this.maxSessions = Math.max(1, maxSessions);
        this.idleTimeoutMs = Math.max(30, idleTimeoutSeconds) * 1000L;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String username = header(session, "X-Username");
        if (username == null || username.isBlank()) {
            session.close(new CloseStatus(4401, "未鉴权"));
            return;
        }
        if (active.incrementAndGet() > maxSessions) {
            active.decrementAndGet();
            send(session, jsonError("并发终端会话已达上限 " + maxSessions));
            session.close(new CloseStatus(4429, "会话数超限"));
            return;
        }
        String componentId = queryParam(session);
        if (componentId == null || componentId.isBlank()) {
            session.close(new CloseStatus(4400, "缺少 componentId"));
            return;
        }
        String agentSession;
        String shell;
        try {
            JsonNode start = componentService.execSessionStart(componentId, null);
            agentSession = start.path("sessionId").asText(null);
            shell = start.path("shell").asText("sh");
        } catch (Exception ex) {  // noqa: BLE001
            send(session, jsonError(ex.getMessage()));
            session.close(new CloseStatus(4400, "无法开启会话"));
            return;
        }
        if (agentSession == null || agentSession.isBlank()) {
            send(session, jsonError("无法开启会话（容器可能未运行）"));
            session.close(new CloseStatus(4400, "无法开启会话"));
            return;
        }
        session.getAttributes().put("componentId", componentId);
        session.getAttributes().put("agentSession", agentSession);
        session.getAttributes().put("username", username);
        lastActivity.put(session.getId(), System.currentTimeMillis());
        session.getAttributes().put("lastPing", System.currentTimeMillis());
        send(session, MAPPER.createObjectNode().put("type", "ready").put("shell", shell).toString());
        ScheduledFuture<?> f = POLLER.scheduleWithFixedDelay(() -> poll(session), 300, 300, TimeUnit.MILLISECONDS);
        pollers.put(session.getId(), f);
        log.info("[CONTAINER EXEC] session opened component={} user={}", componentId, username);
    }

    private void poll(WebSocketSession session) {
        if (!session.isOpen()) {
            return;
        }
        long last = lastActivity.getOrDefault(session.getId(), System.currentTimeMillis());
        if (System.currentTimeMillis() - last > idleTimeoutMs) {
            closeQuietly(session, "{\"type\":\"exit\",\"reason\":\"idle\"}");
            return;
        }
        long lastPing = ((Number) session.getAttributes().getOrDefault("lastPing", 0L)).longValue();
        if (System.currentTimeMillis() - lastPing > 25_000L) {
            session.getAttributes().put("lastPing", System.currentTimeMillis());
            send(session, "{\"type\":\"ping\"}");
        }
        String componentId = (String) session.getAttributes().get("componentId");
        String agentSession = (String) session.getAttributes().get("agentSession");
        try {
            JsonNode node = componentService.execSessionPoll(componentId, agentSession);
            String data = node.path("data").asText("");
            boolean alive = node.path("alive").asBoolean(false);
            if (!data.isEmpty()) {
                send(session, MAPPER.createObjectNode().put("type", "data").put("data", data).toString());
            }
            if (!alive) {
                closeQuietly(session, "{\"type\":\"exit\"}");
                return;
            }
        } catch (Exception ex) {  // noqa: BLE001
            closeQuietly(session, null);
            return;
        }
        downloadTick(session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String componentId = (String) session.getAttributes().get("componentId");
        String agentSession = (String) session.getAttributes().get("agentSession");
        if (componentId == null || agentSession == null) {
            return;
        }
        JsonNode frame = MAPPER.readTree(message.getPayload());
        String type = frame.path("type").asText("");
        if (!type.startsWith("file_")) {
            lastActivity.put(session.getId(), System.currentTimeMillis());
        }
        try {
            switch (type) {
                case "input" -> componentService.execSessionInput(componentId, agentSession,
                        frame.path("data").asText(""));
                case "resize" -> componentService.execSessionResize(componentId, agentSession,
                        frame.path("rows").asInt(24), frame.path("cols").asInt(80));
                case "close" -> session.close(CloseStatus.NORMAL);
                case "pong" -> {
                    // 保活应答（不计入用户活动）
                }
                case "file_list" -> onFileList(session, componentId, frame);
                case "file_upload_start" -> onUploadStart(session, componentId, frame);
                case "file_upload_chunk" -> onUploadChunk(session, componentId, frame);
                case "file_upload_end" -> onUploadEnd(session, componentId);
                case "file_upload_cancel" -> onUploadCancel(session, componentId);
                case "file_download" -> onDownloadStart(session, componentId, frame);
                default -> {
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[CONTAINER EXEC] frame failed: {}", ex.getMessage());
            if (type.startsWith("file_")) {
                send(session, MAPPER.createObjectNode().put("type", "file_error")
                        .put("message", ex.getMessage() == null ? "传输失败" : ex.getMessage()).toString());
            }
        }
    }

    private void onFileList(WebSocketSession session, String componentId, JsonNode frame) throws Exception {
        JsonNode info = componentService.fileList(componentId, frame.path("path").asText("/"));
        var out = MAPPER.createObjectNode().put("type", "file_list").put("path", info.path("path").asText("/"));
        out.set("entries", info.path("entries"));
        if (info.hasNonNull("error")) {
            out.put("error", info.path("error").asText(""));
        }
        send(session, out.toString());
    }

    private void onUploadStart(WebSocketSession session, String componentId, JsonNode frame) throws Exception {
        String path = frame.path("path").asText("");
        String name = frame.path("name").asText("file");
        long size = frame.path("size").asLong(0);
        String upSession = componentService.fileUploadBegin(componentId, path, name, size);
        session.getAttributes().put("uploadSession", upSession);
        session.getAttributes().put("uploadPath", path);
        session.getAttributes().put("uploadName", name);
        session.getAttributes().put("uploadSize", size);
        session.getAttributes().put("uploadReceived", 0L);
        send(session, MAPPER.createObjectNode().put("type", "file_progress").put("dir", "upload")
                .put("received", 0).put("total", size).toString());
    }

    private void onUploadChunk(WebSocketSession session, String componentId, JsonNode frame) throws Exception {
        String upSession = (String) session.getAttributes().get("uploadSession");
        if (upSession == null) {
            throw new IllegalStateException("未开始上传");
        }
        String data = frame.path("data").asText("");
        long received = componentService.fileUploadChunk(componentId, upSession, data);
        session.getAttributes().put("uploadReceived", received);
        send(session, MAPPER.createObjectNode().put("type", "file_progress").put("dir", "upload")
                .put("received", received).put("total", frameSize(session)).toString());
    }

    private void onUploadEnd(WebSocketSession session, String componentId) throws Exception {
        String upSession = (String) session.getAttributes().get("uploadSession");
        if (upSession == null) {
            throw new IllegalStateException("未开始上传");
        }
        String path = (String) session.getAttributes().get("uploadPath");
        String name = (String) session.getAttributes().get("uploadName");
        String username = (String) session.getAttributes().get("username");
        JsonNode info = componentService.fileUploadEnd(componentId, upSession, path, username);
        send(session, MAPPER.createObjectNode().put("type", "file_done").put("dir", "upload")
                .put("name", name == null ? "" : name).put("path", info.path("path").asText(path))
                .put("size", info.path("bytes").asLong(0)).put("sha256", info.path("sha256").asText("")).toString());
        clearUpload(session);
    }

    private void onUploadCancel(WebSocketSession session, String componentId) throws Exception {
        String upSession = (String) session.getAttributes().get("uploadSession");
        if (upSession != null) {
            componentService.fileUploadCancel(componentId, upSession);
        }
        clearUpload(session);
    }

    private void onDownloadStart(WebSocketSession session, String componentId, JsonNode frame) throws Exception {
        String path = frame.path("path").asText("");
        JsonNode info = componentService.fileDownloadBegin(componentId, path);
        session.getAttributes().put("downloadSession", info.path("session").asText(""));
        session.getAttributes().put("downloadName", info.path("name").asText("file"));
        session.getAttributes().put("downloadSize", info.path("size").asLong(0));
        session.getAttributes().put("downloadSha", info.path("sha256").asText(""));
        session.getAttributes().put("downloadOffset", 0L);
        send(session, MAPPER.createObjectNode().put("type", "file_progress").put("dir", "download")
                .put("received", 0).put("total", info.path("size").asLong(0)).toString());
    }

    private void downloadTick(WebSocketSession session) {
        String dl = (String) session.getAttributes().get("downloadSession");
        if (dl == null) {
            return;
        }
        String componentId = (String) session.getAttributes().get("componentId");
        long offset = ((Number) session.getAttributes().getOrDefault("downloadOffset", 0L)).longValue();
        long total = ((Number) session.getAttributes().getOrDefault("downloadSize", 0L)).longValue();
        try {
            JsonNode chunk = componentService.fileDownloadChunk(componentId, dl, offset, FILE_CHUNK);
            String data = chunk.path("data").asText("");
            boolean eof = chunk.path("eof").asBoolean(false);
            send(session, MAPPER.createObjectNode().put("type", "file_chunk").put("data", data).toString());
            long received = offset + (data.length() * 3L / 4L);
            session.getAttributes().put("downloadOffset", received);
            send(session, MAPPER.createObjectNode().put("type", "file_progress").put("dir", "download")
                    .put("received", received).put("total", total).toString());
            if (eof) {
                String name = (String) session.getAttributes().get("downloadName");
                String sha = (String) session.getAttributes().get("downloadSha");
                String username = (String) session.getAttributes().get("username");
                componentService.fileDownloadEnd(componentId, dl, name, total, username);
                send(session, MAPPER.createObjectNode().put("type", "file_done").put("dir", "download")
                        .put("name", name == null ? "" : name).put("size", total).put("sha256", sha == null ? "" : sha).toString());
                session.getAttributes().remove("downloadSession");
            }
        } catch (Exception ex) {  // noqa: BLE001
            session.getAttributes().remove("downloadSession");
            send(session, MAPPER.createObjectNode().put("type", "file_error")
                    .put("message", ex.getMessage() == null ? "下载失败" : ex.getMessage()).toString());
        }
    }

    private long frameSize(WebSocketSession session) {
        return ((Number) session.getAttributes().getOrDefault("uploadSize", 0L)).longValue();
    }

    private void clearUpload(WebSocketSession session) {
        session.getAttributes().remove("uploadSession");
        session.getAttributes().remove("uploadPath");
        session.getAttributes().remove("uploadName");
        session.getAttributes().remove("uploadSize");
        session.getAttributes().remove("uploadReceived");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        ScheduledFuture<?> f = pollers.remove(session.getId());
        if (f != null) {
            f.cancel(true);
        }
        lastActivity.remove(session.getId());
        sendLocks.remove(session.getId());
        active.decrementAndGet();
        String componentId = (String) session.getAttributes().get("componentId");
        String agentSession = (String) session.getAttributes().get("agentSession");
        if (componentId != null && agentSession != null) {
            componentService.execSessionClose(componentId, agentSession);
        }
        String up = (String) session.getAttributes().get("uploadSession");
        if (componentId != null && up != null) {
            componentService.fileUploadCancel(componentId, up);
        }
        String dl = (String) session.getAttributes().get("downloadSession");
        if (componentId != null && dl != null) {
            componentService.fileDownloadEnd(componentId, dl, "", 0, (String) session.getAttributes().get("username"));
        }
        log.info("[CONTAINER EXEC] session closed id={} status={}", session.getId(), status.getCode());
    }

    private void send(WebSocketSession session, String text) {
        Object lock = sendLocks.computeIfAbsent(session.getId(), k -> new Object());
        synchronized (lock) {
            try {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(text));
                }
            } catch (Exception ex) {  // noqa: BLE001
                log.debug("[CONTAINER EXEC] send failed: {}", ex.getMessage());
            }
        }
    }

    private void closeQuietly(WebSocketSession session, String text) {
        try {
            if (text != null) {
                send(session, text);
            }
            session.close(CloseStatus.NORMAL);
        } catch (Exception ignored) {
            // ignore
        }
    }

    private String header(WebSocketSession session, String name) {
        var v = session.getHandshakeHeaders().getFirst(name);
        return v;
    }

    private String queryParam(WebSocketSession session) {
        URI uri = session.getUri();
        if (uri == null || uri.getQuery() == null) {
            return null;
        }
        for (String pair : uri.getQuery().split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && "componentId".equals(pair.substring(0, eq))) {
                return java.net.URLDecoder.decode(pair.substring(eq + 1), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private String jsonError(String message) {
        return MAPPER.createObjectNode().put("type", "error")
                .put("message", message == null ? "error" : message).toString();
    }
}
