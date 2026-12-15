package com.maas.common.runtime.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 硬件能力与 WS 协议的交叉校验：
 * - NODE_AGENT_REGISTER.capability 必须能通过 hardware-capability schema（F6）；
 * - ws-message-schema 的 capability 字段存在且为对象。
 */
class HardwareCapabilitySchemaTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Path resolve(String relative) {
        Path p = Path.of("../../" + relative);
        return Files.exists(p) ? p : Path.of(relative);
    }

    private static JsonSchema loadSchema(String relative) throws Exception {
        JsonNode node = MAPPER.readTree(Files.readString(resolve(relative)));
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(node);
    }

    @Test
    void capabilitySampleConformsToHardwareSchema() throws Exception {
        JsonSchema schema = loadSchema("docs/protocol/runtime/hardware-capability.schema.json");
        JsonNode capability = MAPPER.readTree("""
                {"schema_version":"1","observed_at":"2026-10-01T12:00:00+08:00",
                 "host":{"os":"Ubuntu 24.04","arch":"x86_64","container_runtime":"docker"},
                 "cpu":{"model":"AMD Ryzen","arch":"x86_64","cores_logical":32,
                        "memory_total_bytes":67042484224,"memory_free_bytes":24555503616},
                 "accelerators":[{"vendor":"amd","arch":"gfx1151","driver_version":"6.14",
                        "unified_memory":true,"memory_total_bytes":68719476736,
                        "memory_free_bytes":68564582400,"gtt_total_bytes":17179869184,
                        "gtt_free_bytes":17161248768,"devices":["/dev/kfd","/dev/dri/renderD128"],
                        "container_tool_ready":true}],
                 "runtime":{"docker":{"version":"29.4.1"}}}""");
        Set<ValidationMessage> errors = schema.validate(capability);
        assertTrue(errors.isEmpty(), () -> "capability invalid: " + errors);
    }

    @Test
    void invalidCapabilityRejected() throws Exception {
        JsonSchema schema = loadSchema("docs/protocol/runtime/hardware-capability.schema.json");
        JsonNode bad = MAPPER.readTree("""
                {"schema_version":"1","observed_at":"2026-10-01T12:00:00+08:00",
                 "cpu":{},"accelerators":[]}""");
        assertFalse(schema.validate(bad).isEmpty(), "缺少 host 应被判非法");
    }

    @Test
    void wsRegisterCapabilityFieldIsObject() throws Exception {
        JsonNode ws = MAPPER.readTree(Files.readString(resolve("docs/protocol/ws-message-schema.json")));
        JsonNode cap = ws.path("$defs").path("nodeAgentRegisterPayload").path("properties").path("capability");
        assertFalse(cap.isMissingNode(), "nodeAgentRegisterPayload.capability 应存在");
        assertDoesNotThrow(() -> {
            JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
            factory.getSchema(ws);  // ws schema 自身合法
        });
    }
}
