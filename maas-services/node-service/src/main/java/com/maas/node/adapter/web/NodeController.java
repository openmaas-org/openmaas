/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.node.adapter.web.dto.ComponentDeployRequest;
import com.maas.node.adapter.web.dto.EngineDeployRequest;
import com.maas.node.adapter.web.dto.NodeComponentResponse;
import com.maas.node.adapter.web.dto.NodeResponse;
import com.maas.node.app.service.NodeComponentService;
import com.maas.node.app.service.JoinCodeService;
import com.maas.node.app.support.NodeJoinCommandBuilder;
import com.maas.node.app.support.PublicUrlResolver;
import com.maas.node.domain.entity.Node;
import com.maas.node.app.service.EngineResolver;
import com.maas.node.app.service.EngineDeploymentService;
import com.maas.node.app.service.NodeFitService;
import com.maas.node.app.service.NodeRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 节点管理接口（基础设施 → 计算节点）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "节点-计算节点")
@RestController
@RequestMapping("/api/v1/nodes")
@RequirePermission(module = "node", action = "read")
public class NodeController {

    private final NodeRegistryService registryService;
    private final NodeComponentService componentService;
    private final NodeWebAssembler assembler;
    private final String bootstrapToken;
    private final String publicHost;
    private final String installScriptBase;
    private final String scriptDir;
    private final String registryHost;
    private final String registryScheme;
    private final String internalToken;
    private final String registryCaFile;
    private final String agentImage;
    private final JoinCodeService joinCodeService;
    private final EngineResolver engineResolver;
    private final NodeFitService nodeFitService;
    private final EngineDeploymentService engineDeploymentService;
    private final ObjectMapper objectMapper;
    private static final Set<String> ALLOWED_SCRIPTS = Set.of(
            "install.sh", "install-control-plane.sh", "install-node-agent.sh",
            "install-node-agent.ps1", "bootstrap-windows.ps1", "ca.crt", "detect-env.sh",
            "build-base.sh", "build-components.sh", "Dockerfile.base",
            "fix-docker-insecure-registry.sh");

    public NodeController(NodeRegistryService registryService, NodeComponentService componentService,
                          NodeWebAssembler assembler,
                          @Value("${maas.node.bootstrap-token:dev-bootstrap-token}")
                          String bootstrapToken,
                          @Value("${maas.node.public-host:}") String publicHost,
                          @Value("${maas.node.install-script-base:}")
                          String installScriptBase,
                          @Value("${maas.node.script-dir:/app/scripts}") String scriptDir,
                          @Value("${maas.node.registry-host:}") String registryHost,
                          @Value("${maas.node.registry-scheme:http}") String registryScheme,
                          @Value("${maas.internal-token:}") String internalToken,
                          @Value("${maas.node.registry-ca-file:/app/certs/ca.crt}") String registryCaFile,
                          @Value("${maas.node.agent-image:}") String agentImage,
                          JoinCodeService joinCodeService,
                          EngineResolver engineResolver,
                          NodeFitService nodeFitService,
                          EngineDeploymentService engineDeploymentService,
                          ObjectMapper objectMapper) {
        this.registryService = registryService;
        this.componentService = componentService;
        this.assembler = assembler;
        this.bootstrapToken = bootstrapToken;
        this.publicHost = publicHost;
        this.installScriptBase = installScriptBase;
        this.scriptDir = scriptDir;
        this.registryHost = registryHost;
        this.registryScheme = registryScheme;
        this.internalToken = internalToken;
        this.registryCaFile = registryCaFile;
        this.agentImage = agentImage;
        this.joinCodeService = joinCodeService;
        this.engineResolver = engineResolver;
        this.nodeFitService = nodeFitService;
        this.engineDeploymentService = engineDeploymentService;
        this.objectMapper = objectMapper;
    }

    /**
     * 托管安装脚本（免鉴权；白名单文件）。供计算节点 curl 获取，避免依赖 Gitee/GitHub。
     *
     * @param file 脚本文件名
     * @return 脚本内容（text/plain）
     */
    @Operation(summary = "托管安装脚本")
    @GetMapping("/install-script/{file}")
    public ResponseEntity<String> installScript(@PathVariable String file,
                                                @RequestParam(required = false) String join,
                                                HttpServletRequest request) {
        if (!ALLOWED_SCRIPTS.contains(file)) {
            return ResponseEntity.notFound().build();
        }
        // TLS 模式下节点下载 CA（供信任导入）
        if ("ca.crt".equals(file)) {
            Path ca = Path.of(registryCaFile);
            if (!Files.isRegularFile(ca)) {
                return ResponseEntity.notFound().build();
            }
            try {
                return ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType("application/x-x509-ca-cert"))
                        .body(Files.readString(ca));
            } catch (Exception ex) {
                return ResponseEntity.internalServerError().body("read ca failed: " + ex.getMessage());
            }
        }
        Path dir = Path.of(scriptDir);
        if (!Files.isDirectory(dir)) {
            dir = Path.of("deploy/scripts");
        }
        Path path = dir.resolve(file);
        if (!Files.isRegularFile(path)) {
            return ResponseEntity.notFound().build();
        }
        try {
            String script = Files.readString(path);
            JoinCodeService.Payload payload = null;
            if (join != null && !join.isBlank()) {
                payload = joinCodeService.verify(join);
                if (payload == null) {
                    return ResponseEntity.badRequest()
                            .contentType(MediaType.TEXT_PLAIN)
                            .body("[error] 无效或已过期的接入码（join code）");
                }
            }
            // Windows 短命令引导：纯 ASCII，替换下载 URL 后直接返回（不加 BOM，供 iex 安全解码）
            if ("bootstrap-windows.ps1".equals(file)) {
                String url = resolveBase(request, payload) + "/install-node-agent.ps1?join=" + join;
                String body = script.replace("__MAAS_PS1_URL__", url.replace("'", "''"));
                return ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType("text/plain; charset=UTF-8"))
                        .body(body);
            }
            String body = injectDefaults(script, payload, file, request);
            if (file.endsWith(".ps1")) {
                // 前置 UTF-8 BOM：保证以文件方式执行（powershell -File）时正确解析中文
                body = "\uFEFF" + body;
            }
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/plain; charset=UTF-8"))
                    .body(body);
        } catch (Exception ex) {
            return ResponseEntity.internalServerError().body("read script failed: " + ex.getMessage());
        }
    }

    /** 解析安装脚本基址：join 注入 > 配置 > 请求头推导。 */
    private String resolveBase(HttpServletRequest request, JoinCodeService.Payload payload) {
        if (payload != null && payload.scriptBase() != null && !payload.scriptBase().isBlank()) {
            return normalizeBase(payload.scriptBase());
        }
        if (installScriptBase != null && !installScriptBase.isBlank()) {
            return normalizeBase(installScriptBase);
        }
        String scheme = PublicUrlResolver.scheme(request);
        String host = PublicUrlResolver.host(publicHost, request);
        return scheme + "://" + host + "/api/v1/nodes/install-script";
    }

    private static String normalizeBase(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 去除 host[:port] 中的端口（保留 IPv6 方括号）。 */
    private static String hostOnly(String host) {
        if (host == null) {
            return "";
        }
        String value = host.trim();
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            return end >= 0 ? value.substring(0, end + 1) : value;
        }
        int colon = value.indexOf(':');
        return colon >= 0 ? value.substring(0, colon) : value;
    }

    /** 在脚本头部注入默认值（服务端下发；脚本参数/环境变量优先级更高）。 */
    private String injectDefaults(String script, JoinCodeService.Payload payload, String file,
                                  HttpServletRequest request) {
        String resolvedHost = PublicUrlResolver.host(publicHost, request);
        String host = payload != null && payload.controlHost() != null
                ? payload.controlHost() : resolvedHost;
        String registry = payload != null && payload.registry() != null ? payload.registry()
                : (registryHost != null && !registryHost.isBlank()
                    ? registryHost : hostOnly(host) + ":15000");
        String scriptBase = payload != null && payload.scriptBase() != null
                ? payload.scriptBase() : resolveBase(request, payload);
        String token = payload != null && payload.bootstrapToken() != null ? payload.bootstrapToken() : "";
        String block;
        String scheme = registryScheme == null || registryScheme.isBlank() ? "http" : registryScheme;
        if (file.endsWith(".ps1")) {
            block = "# --- injected by control plane (env takes precedence) ---\n"
                    + "$INJECTED_CONTROL_HOST='" + escPs(host) + "'\n"
                    + "$INJECTED_REGISTRY='" + escPs(registry) + "'\n"
                    + "$INJECTED_REGISTRY_SCHEME='" + escPs(scheme) + "'\n"
                    + "$INJECTED_SCRIPT_BASE_URL='" + escPs(scriptBase) + "'\n"
                    + "$INJECTED_BOOTSTRAP_TOKEN='" + escPs(token) + "'\n"
                    + "$INJECTED_INTERNAL_TOKEN='" + escPs(internalToken) + "'\n"
                    + "$INJECTED_AGENT_IMAGE='" + escPs(agentImage) + "'\n"
                    + "$INJECTED_AGENT_VERSION='" + escPs(agentVersion()) + "'\n";
        } else {
            block = "# --- injected by control plane (scripts args/env take precedence) ---\n"
                    + "INJECTED_CONTROL_HOST='" + esc(host) + "'\n"
                    + "INJECTED_REGISTRY='" + esc(registry) + "'\n"
                    + "INJECTED_REGISTRY_SCHEME='" + esc(scheme) + "'\n"
                    + "INJECTED_SCRIPT_BASE_URL='" + esc(scriptBase) + "'\n"
                    + "INJECTED_BOOTSTRAP_TOKEN='" + esc(token) + "'\n"
                    + "INJECTED_INTERNAL_TOKEN='" + esc(internalToken) + "'\n"
                    + "INJECTED_AGENT_IMAGE='" + esc(agentImage) + "'\n"
                    + "INJECTED_AGENT_VERSION='" + esc(agentVersion()) + "'\n";
        }
        if (file.endsWith(".ps1")) {
            // PowerShell 无 shebang：注入块前置到最顶部（避免落入 <# #> 注释）
            return block + script;
        }
        int idx = script.indexOf('\n');
        return idx < 0 ? block + script : script.substring(0, idx + 1) + block + script.substring(idx + 1);
    }

    /** 期望 node-agent 版本（镜像 tag）。 */
    private String agentVersion() {
        if (agentImage == null || agentImage.isBlank()) {
            return "";
        }
        // 必须剥离 @sha256:digest，否则注入的 MAAS_AGENT_VERSION 会变成摘要。
        String ref = agentImage.split("@", 2)[0];
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(colon + 1) : "";
    }

    private static String esc(String value) {
        return value == null ? "" : value.replace("'", "'\\''");
    }

    private static String escPs(String value) {
        return value == null ? "" : value.replace("'", "''");
    }

    /**
     * 一键接入：生成计算节点安装命令。
     *
     * <p>控制面地址优先取配置 {@code maas.node.public-host}（宿主机可达地址，如 192.0.2.10:18080）；
     * 未配置时回退请求头（可能为容器内地址，需部署时显式配置）。</p>
     */
    @Operation(summary = "一键接入命令")
    @RequirePermission(module = "node", action = "create")
    @GetMapping("/join-command")
    public Result<JoinCommandResponse> joinCommand(HttpServletRequest request) {
        String host = PublicUrlResolver.host(publicHost, request);
        String base = resolveBase(request, null);
        String registry = registryHost;
        if (registry == null || registry.isBlank()) {
            registry = hostOnly(host) + ":15000";
        }
        JoinCodeService.Issued issued = joinCodeService.issue(
                new JoinCodeService.Payload(host, registry, bootstrapToken, base));
        String code = issued.code();
        String command = NodeJoinCommandBuilder.linux(base, code);
        // Windows：短命令走 ASCII 引导脚本（与 Linux 对称；中文由引导下载的 BOM 脚本以 -File 执行）
        String windowsCommand = NodeJoinCommandBuilder.windows(base, code);
        return Result.ok(new JoinCommandResponse(command, windowsCommand, host, registry, base,
                agentImage, bootstrapToken != null, issued.expiresAt()));
    }

    /** 一键接入响应。 */
    public record JoinCommandResponse(String command, String windowsCommand, String host,
                                      String registryHost, String installScriptBase, String agentImage,
                                      boolean tokenConfigured, long expiresAt) { }

    /** 节点列表（可按状态/关键字过滤）。 */
    @Operation(summary = "节点列表")
    @GetMapping
    public Result<List<NodeResponse>> list(@RequestParam(required = false) String status,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(defaultValue = "false") boolean includeDecommissioned) {
        List<com.maas.node.domain.entity.Node> raw = registryService.listAll().stream()
                .filter(n -> includeDecommissioned
                        || !Node.STATUS_DECOMMISSIONED.equals(n.getStatus()))
                .filter(n -> status == null || status.isBlank() || status.equals(n.getStatus()))
                .filter(n -> keyword == null || keyword.isBlank()
                        || (n.getNodeId() != null && n.getNodeId().toLowerCase()
                            .contains(keyword.trim().toLowerCase()))
                        || (n.getHostname() != null && n.getHostname().toLowerCase()
                            .contains(keyword.trim().toLowerCase())))
                .toList();
        return Result.ok(assembler.toNodeResponses(raw));
    }

    /** 节点分页列表（异步列表用）。 */
    @Operation(summary = "节点分页列表")
    @GetMapping("/page")
    public Result<PageResult<NodeResponse>> page(@RequestParam(defaultValue = "1") long page,
                                                 @RequestParam(defaultValue = "20") long size,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(defaultValue = "false") boolean includeDecommissioned) {
        PageResult<com.maas.node.domain.entity.Node> result =
                registryService.page(status, keyword, includeDecommissioned, page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                assembler.toNodeResponses(result.records())));
    }

    /** 节点详情。 */
    @Operation(summary = "节点详情")
    @GetMapping("/{nodeId}")
    public Result<NodeResponse> detail(@PathVariable String nodeId) {
        return Result.ok(assembler.toResponse(registryService.require(nodeId)));
    }

    /** 节点可用引擎（推荐/可用/实验 + 原因）。 */
    @Operation(summary = "节点可用引擎")
    @GetMapping("/{nodeId}/engines")
    public Result<EngineResolver.EngineCompatibilityResponse> engines(@PathVariable String nodeId) {
        Node node = registryService.require(nodeId);
        return Result.ok(engineResolver.resolve(capabilityOf(node)));
    }

    /** 节点模型适配（估算能否运行 + re-plan 备选）。 */
    @Operation(summary = "节点模型适配")
    @GetMapping("/{nodeId}/fit")
    public Result<NodeFitService.NodeFitResponse> fit(
            @PathVariable String nodeId,
            @RequestParam Long modelId,
            @RequestParam(required = false, defaultValue = "0") Integer contextLength,
            @RequestParam(required = false, defaultValue = "1") Integer batch) {
        Node node = registryService.require(nodeId);
        return Result.ok(nodeFitService.fit(capabilityOf(node), modelId, node.getTenantId(),
                contextLength, batch));
    }

    /** 在节点上部署引擎（按后端选择清单镜像 + 渲染启动模板）。 */
    @Operation(summary = "部署引擎")
    @RequirePermission(module = "node", action = "create")
    @PostMapping("/{nodeId}/engines/{engineId}/deploy")
    public Result<NodeComponentResponse> deployEngine(
            @PathVariable String nodeId,
            @PathVariable String engineId,
            @Valid @RequestBody EngineDeployRequest request) {
        return Result.ok(assembler.toResponse(
                engineDeploymentService.deploy(nodeId, engineId, request)));
    }

    /** 解析节点硬件能力 JSON。 */
    private JsonNode capabilityOf(Node node) {
        if (node.getCapabilityJson() == null || node.getCapabilityJson().isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(node.getCapabilityJson());
        } catch (Exception ignored) {  // noqa: BLE001 - 能力解析失败按空处理
            return null;
        }
    }

    /** 重命名节点。 */
    @Operation(summary = "重命名节点")
    @RequirePermission(module = "node", action = "update")
    @PutMapping("/{nodeId}")
    public Result<NodeResponse> rename(@PathVariable String nodeId,
                                       @RequestBody java.util.Map<String, String> body) {
        return Result.ok(assembler.toResponse(registryService.rename(nodeId, body.get("name"))));
    }

    /** 启用/禁用节点。 */
    @Operation(summary = "启用/禁用节点")
    @RequirePermission(module = "node", action = "update")
    @PutMapping("/{nodeId}/status")
    public Result<NodeResponse> setStatus(@PathVariable String nodeId,
                                          @RequestParam String status) {
        return Result.ok(assembler.toResponse(registryService.setStatus(nodeId, status)));
    }

    /** 移除节点（排空组件 + 墓碑）。 */
    @Operation(summary = "移除节点")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{nodeId}/decommission")
    public Result<NodeResponse> decommission(@PathVariable String nodeId) {
        return Result.ok(assembler.toResponse(registryService.decommission(nodeId)));
    }

    /** 彻底删除节点（仅已移除）。 */
    @Operation(summary = "彻底删除节点")
    @RequirePermission(module = "node", action = "delete")
    @PostMapping("/{nodeId}/purge")
    public Result<Void> purge(@PathVariable String nodeId) {
        registryService.purge(nodeId);
        return Result.ok();
    }

    /** 刷新更新检测（清除缓存并重新比对）。 */
    @Operation(summary = "刷新更新检测")
    @GetMapping("/{nodeId}/check-update")
    public Result<NodeRegistryService.AgentUpdateInfo> checkUpdate(@PathVariable String nodeId) {
        return Result.ok(registryService.refreshUpdateInfo(nodeId));
    }

    /** 更新节点代理（下发 update_agent 自更新）。 */
    @Operation(summary = "更新节点代理")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{nodeId}/update-agent")
    public Result<Void> updateAgent(@PathVariable String nodeId) {
        registryService.updateAgent(nodeId);
        return Result.ok();
    }

    /** 回收失效组件容器（节点侧 prune）。 */
    @Operation(summary = "回收失效组件容器")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{nodeId}/components/prune")
    public Result<Void> pruneComponents(@PathVariable String nodeId) {
        componentService.prune(nodeId);
        return Result.ok();
    }

    /** 节点生命周期事件。 */
    @Operation(summary = "节点生命周期事件")
    @GetMapping("/{nodeId}/events")
    public Result<List<java.util.Map<String, Object>>> events(@PathVariable String nodeId) {
        registryService.require(nodeId);
        return Result.ok(registryService.events(nodeId).stream().map(e -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("type", e.getType());
            m.put("detail", e.getDetail());
            m.put("actor", e.getActor());
            m.put("createdAt", e.getCreatedAt());
            return m;
        }).toList());
    }

    /** 移除节点（软删）。 */
    @Operation(summary = "移除节点")
    @RequirePermission(module = "node", action = "delete")
    @DeleteMapping("/{nodeId}")
    public Result<Void> delete(@PathVariable String nodeId) {
        registryService.softDelete(nodeId);
        return Result.ok();
    }

    /** 节点组件列表。 */
    @Operation(summary = "节点组件列表")
    @GetMapping("/{nodeId}/components")
    public Result<List<NodeComponentResponse>> components(@PathVariable String nodeId) {
        registryService.require(nodeId);
        return Result.ok(componentService.listByNode(nodeId).stream()
                .map(assembler::toResponse).toList());
    }

    /** 部署组件。 */
    @Operation(summary = "部署组件")
    @RequirePermission(module = "node", action = "create")
    @PostMapping("/{nodeId}/components")
    public Result<NodeComponentResponse> deploy(@PathVariable String nodeId,
                                                @Valid @RequestBody ComponentDeployRequest request,
                                                @RequestParam(defaultValue = "false") boolean wait) {
        var component = componentService.deploy(nodeId, new NodeComponentService.DeployCmd(
                request.role(), request.name(), request.image(), request.tag(), request.replicas(),
                request.env(), request.ports(), request.resources(), request.volumes(),
                request.restartPolicy(), request.logLevel(), request.command(), request.privileged()));
        if (wait) {
            component = componentService.awaitDeploy(component.getComponentId(), 60_000L);
        }
        return Result.ok(assembler.toResponse(component));
    }
}
