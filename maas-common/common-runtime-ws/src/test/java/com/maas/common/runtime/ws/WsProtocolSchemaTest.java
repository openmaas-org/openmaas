package com.maas.common.runtime.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 校验 Java 侧消息与 docs/protocol/ws-message-schema.json 一致（双向校验的 Java 端）。
 * 运行目录为模块目录，schema 位于 ../../docs/protocol/ws-message-schema.json。
 */
class WsProtocolSchemaTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonSchema loadSchema() throws Exception {
        Path path = Path.of("../../docs/protocol/ws-message-schema.json");
        if (!Files.exists(path)) {
            path = Path.of("docs/protocol/ws-message-schema.json");
        }
        JsonNode schemaNode = MAPPER.readTree(Files.readString(path));
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(schemaNode);
    }

    private static final String[] VALID_SAMPLES = {
            "{\"type\":\"AUTH\",\"msgId\":\"m1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000000,\"payload\":{\"token\":\"boot-token\"}}",
            "{\"type\":\"AUTH_ACK\",\"msgId\":\"m2\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000001,\"payload\":{\"ok\":true,\"serverTime\":1730000000001,\"heartbeatIntervalSeconds\":30}}",
            "{\"type\":\"NODE_REGISTER\",\"msgId\":\"m3\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000002,\"payload\":{\"capabilities\":{\"gpuType\":\"A100-80G\",\"gpuCount\":2,\"gpuMemMb\":81920},\"runningTasks\":[],\"runtimeCapabilities\":{\"backends\":[\"vllm\",\"transformers\"]}}}",
            "{\"type\":\"NODE_STATUS\",\"msgId\":\"m4\",\"runtimeType\":\"model-inference-worker\",\"nodeId\":\"n2\",\"tenantId\":1,\"timestamp\":1730000000003,\"payload\":{\"status\":\"busy\",\"gpuUtil\":0.72}}",
            "{\"type\":\"PING\",\"msgId\":\"m5\",\"runtimeType\":\"model-puller\",\"nodeId\":\"n3\",\"tenantId\":1,\"timestamp\":1730000000004}",
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"m6\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000005,\"payload\":{\"component\":\"model-trainer\",\"timeoutSeconds\":86400,\"spec\":{\"baseModelUri\":\"s3://m/base\",\"datasetUri\":\"s3://m/data\",\"method\":\"qlora\",\"outputUri\":\"s3://m/out\",\"backend\":\"auto\",\"precision\":\"bf16\"}}}",
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"m7\",\"taskId\":\"t2\",\"runtimeType\":\"model-puller\",\"nodeId\":\"n3\",\"tenantId\":1,\"timestamp\":1730000000006,\"payload\":{\"component\":\"model-puller\",\"timeoutSeconds\":3600,\"spec\":{\"source\":\"modelscope\",\"repoId\":\"Qwen/Qwen2.5-0.5B\",\"targetUri\":\"s3://m/base/qwen\",\"excludePatterns\":[\"*.bin\"],\"endpoint\":\"https://modelscope.cn\"}}}",
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"m15\",\"taskId\":\"t4\",\"runtimeType\":\"model-inference-worker\",\"nodeId\":\"n2\",\"tenantId\":1,\"timestamp\":1730000000014,\"payload\":{\"component\":\"model-inference-worker\",\"timeoutSeconds\":600,\"spec\":{\"endpointId\":\"t4\",\"modelUri\":\"s3://m/base\",\"baseModelUri\":\"s3://m/base\",\"engine\":\"transformers\",\"backend\":\"transformers\",\"precision\":\"fp32\",\"device\":\"cpu\",\"port\":8000,\"adapterUri\":\"s3://m/lora\",\"loraUri\":\"s3://m/lora\",\"loraName\":\"demo-lora\",\"maxLoras\":1,\"maxLoraRank\":16,\"dryRun\":false,\"gpuMemoryUtil\":0.1,\"maxModelLen\":4096}}}",
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"m29\",\"taskId\":\"img1\",\"runtimeType\":\"imagegen-worker\",\"nodeId\":\"n5\",\"tenantId\":1,\"timestamp\":1730000000029,\"payload\":{\"component\":\"imagegen-worker\",\"timeoutSeconds\":300,\"spec\":{\"modelId\":\"sdxl-base-1.0\",\"baseModelUri\":\"s3://maas-models/base/sdxl/\",\"baseDigest\":\"sha256:base\",\"prompt\":\"a cat\",\"width\":1024,\"height\":1024,\"steps\":30,\"cfg\":7.0,\"scheduler\":\"euler\",\"snapshotEnabled\":true,\"snapshotIntervalSteps\":5,\"outputBucket\":\"maas-models\",\"outputPrefix\":\"images/1/\",\"postprocess\":{\"watermark\":true,\"nsfw\":true}}}}",
            "{\"type\":\"TASK_ACK\",\"msgId\":\"m8\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000007,\"payload\":{\"accepted\":true}}",
            "{\"type\":\"TASK_PROGRESS\",\"msgId\":\"m9\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000008,\"payload\":{\"phase\":\"train\",\"progress\":42,\"step\":100,\"totalSteps\":238,\"metrics\":{\"loss\":0.81}}}",
            "{\"type\":\"TASK_SNAPSHOT\",\"msgId\":\"m9b\",\"taskId\":\"img1\",\"runtimeType\":\"imagegen-worker\",\"nodeId\":\"n5\",\"tenantId\":1,\"timestamp\":1730000000008,\"payload\":{\"step\":6,\"totalSteps\":30,\"bucket\":\"maas-models\",\"key\":\"images/1/img1/snapshots/step-0006.png\",\"checksum\":\"sha256:snapshot\",\"sizeBytes\":1234}}",
            "{\"type\":\"TASK_LOG\",\"msgId\":\"m10\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000009,\"payload\":{\"level\":\"INFO\",\"message\":\"epoch 1 done\",\"seq\":7}}",
            "{\"type\":\"TASK_RESULT\",\"msgId\":\"m11\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000010,\"payload\":{\"status\":\"succeeded\",\"outputUri\":\"s3://m/out\",\"durationMs\":123456}}",
            "{\"type\":\"TASK_ERROR\",\"msgId\":\"m12\",\"taskId\":\"t3\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000011,\"payload\":{\"code\":4200,\"message\":\"CUDA out of memory\",\"retryable\":true}}",
            "{\"type\":\"TASK_ERROR\",\"msgId\":\"m28\",\"taskId\":\"t5\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000018,\"payload\":{\"code\":4402,\"message\":\"training env unsupported\",\"retryable\":false}}",
            "{\"type\":\"TASK_CANCEL\",\"msgId\":\"m13\",\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1730000000012,\"payload\":{\"reason\":\"user requested\"}}",
            "{\"type\":\"CONFIG_UPDATE\",\"msgId\":\"m14\",\"runtimeType\":\"model-inference-worker\",\"nodeId\":\"n2\",\"tenantId\":1,\"timestamp\":1730000000013,\"payload\":{\"params\":{\"logLevel\":\"DEBUG\"}}}",
            "{\"type\":\"GPU_REGISTER\",\"msgId\":\"m16\",\"runtimeType\":\"gpu-agent\",\"nodeId\":\"n4\",\"tenantId\":0,\"timestamp\":1730000000015,\"payload\":{\"hostname\":\"solomon-395\",\"rocmVersion\":\"7.2.53211\",\"gpus\":[{\"deviceIndex\":0,\"vendor\":\"amd\",\"arch\":\"gfx1151\",\"vramTotalBytes\":68719476736}]}}",
            "{\"type\":\"GPU_REPORT\",\"msgId\":\"m17\",\"runtimeType\":\"gpu-agent\",\"nodeId\":\"n4\",\"tenantId\":0,\"timestamp\":1730000000016,\"payload\":{\"gpus\":[{\"deviceIndex\":0,\"vramTotalBytes\":68719476736,\"vramUsedBytes\":8000000000,\"vramFreeBytes\":60719476736,\"utilPercent\":12,\"tempC\":48,\"powerW\":35,\"state\":\"active\",\"containers\":[{\"name\":\"maas-model-inference-worker\",\"pids\":[274],\"vramUsedBytes\":8000000000,\"taskId\":\"2104\",\"runtimeType\":\"model-inference-worker\"}]}]}}",
            "{\"type\":\"NODE_STATUS\",\"msgId\":\"m18\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":0,\"timestamp\":1730000000017,\"payload\":{\"status\":\"busy\",\"tasks\":[{\"taskId\":\"t1\",\"runtimeType\":\"model-trainer\",\"gpuIndex\":0,\"vramUsedBytes\":9000000000,\"lastActiveAt\":\"2026-09-29T00:00:00Z\"}]}}"
    ,
            // ---- node-agent（M3） ----
            "{\"type\":\"NODE_AGENT_REGISTER\",\"msgId\":\"m20\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000020,\"payload\":{\"hostname\":\"gpu-01\",\"ipAddress\":\"10.0.0.11\",\"agentVersion\":\"0.1.0\",\"env\":{\"gpus\":[{\"index\":0,\"vendor\":\"amd\",\"name\":\"Radeon 8060S\",\"driverVersion\":\"6.x\",\"memoryTotalBytes\":68719476736,\"utilPercent\":12,\"rocmVersion\":\"7.2\"}],\"rocmVersion\":\"7.2\",\"pythonVersion\":\"3.11.9\",\"os\":\"Ubuntu 22.04\",\"dockerVersion\":\"27.0\"},\"components\":[]}}",
            "{\"type\":\"NODE_AGENT_HEARTBEAT\",\"msgId\":\"m21\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000021,\"payload\":{\"ts\":\"2026-09-30T10:00:10Z\",\"loadAvg\":0.4,\"memFreeBytes\":30000000000,\"components\":[]}}",
            "{\"type\":\"COMPONENT_STATUS\",\"msgId\":\"m22\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000022,\"payload\":{\"componentId\":\"9001\",\"role\":\"model-inference-worker\",\"name\":\"infer-worker-1\",\"status\":\"running\",\"containerId\":\"abc\"}}",
            "{\"type\":\"COMPONENT_LOG\",\"msgId\":\"m23\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000023,\"payload\":{\"componentId\":\"9001\",\"stream\":\"stdout\",\"seq\":7,\"lines\":[\"loading model\",\"ready\"]}}",
            "{\"type\":\"NODE_CMD\",\"msgId\":\"m24\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000024,\"payload\":{\"commandId\":\"cmd-1\",\"command\":\"deploy\",\"componentId\":\"9001\",\"timeoutSeconds\":300,\"spec\":{\"componentId\":\"9001\",\"role\":\"model-inference-worker\",\"name\":\"infer-worker-1\",\"image\":\"maas/model-inference-worker\",\"tag\":\"0.1.0\",\"replicas\":1,\"ports\":[{\"name\":\"http\",\"containerPort\":8000,\"protocol\":\"tcp\"}],\"resources\":{\"cpu\":4,\"memory\":16384,\"gpuCount\":1},\"restartPolicy\":\"unless-stopped\",\"logLevel\":\"INFO\"}}}",
            "{\"type\":\"NODE_CMD_ACK\",\"msgId\":\"m25\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000025,\"payload\":{\"commandId\":\"cmd-1\",\"accepted\":true}}",
            "{\"type\":\"NODE_CMD_RESULT\",\"msgId\":\"m26\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000026,\"payload\":{\"commandId\":\"cmd-1\",\"componentId\":\"9001\",\"command\":\"deploy\",\"ok\":true,\"component\":{\"componentId\":\"9001\",\"role\":\"model-inference-worker\",\"name\":\"infer-worker-1\",\"status\":\"running\"}}}",
            "{\"type\":\"NODE_CMD\",\"msgId\":\"m27\",\"runtimeType\":\"node-agent\",\"nodeId\":\"a1b2c3d4e5f6\",\"tenantId\":0,\"timestamp\":1730000000027,\"payload\":{\"commandId\":\"cmd-2\",\"command\":\"log_search\",\"componentId\":\"9001\",\"query\":{\"keyword\":\"error\",\"page\":1,\"size\":100}}}"
    };

    private static final String[] INVALID_SAMPLES = {
            // 缺 tenantId
            "{\"type\":\"PING\",\"msgId\":\"x1\",\"runtimeType\":\"model-puller\",\"nodeId\":\"n3\",\"timestamp\":1}",
            // 未知 runtimeType
            "{\"type\":\"PING\",\"msgId\":\"x2\",\"runtimeType\":\"model-unknown\",\"nodeId\":\"n3\",\"tenantId\":1,\"timestamp\":1}",
            // 未知错误码
            "{\"type\":\"TASK_ERROR\",\"msgId\":\"x3\",\"taskId\":\"t\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1,\"payload\":{\"code\":9999,\"message\":\"x\",\"retryable\":true}}",
            // TASK_ASSIGN pull spec 缺 targetUri
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"x4\",\"taskId\":\"t\",\"runtimeType\":\"model-puller\",\"nodeId\":\"n3\",\"tenantId\":1,\"timestamp\":1,\"payload\":{\"component\":\"model-puller\",\"timeoutSeconds\":10,\"spec\":{\"source\":\"hf\",\"repoId\":\"r\"}}}",
            // TASK_ASSIGN train spec 非法 backend
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"x5\",\"taskId\":\"t\",\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,\"timestamp\":1,\"payload\":{\"component\":\"model-trainer\",\"timeoutSeconds\":10,\"spec\":{\"baseModelUri\":\"s3://m/base\",\"datasetUri\":\"s3://m/data\",\"method\":\"lora\",\"outputUri\":\"s3://m/out\",\"backend\":\"tpu\"}}}",
            // TASK_ASSIGN serve spec 非法 engine
            "{\"type\":\"TASK_ASSIGN\",\"msgId\":\"x6\",\"taskId\":\"t\",\"runtimeType\":\"model-inference-worker\",\"nodeId\":\"n2\",\"tenantId\":1,\"timestamp\":1,\"payload\":{\"component\":\"model-inference-worker\",\"timeoutSeconds\":10,\"spec\":{\"modelUri\":\"s3://m/base\",\"engine\":\"tpu\",\"port\":8000}}}",
            // GPU_REPORT 缺 vramFreeBytes
            "{\"type\":\"GPU_REPORT\",\"msgId\":\"x7\",\"runtimeType\":\"gpu-agent\",\"nodeId\":\"n4\",\"tenantId\":0,\"timestamp\":1,\"payload\":{\"gpus\":[{\"deviceIndex\":0,\"vramTotalBytes\":64,\"vramUsedBytes\":8}]}}",
            // NODE_CMD 未知 command
            "{\"type\":\"NODE_CMD\",\"msgId\":\"x8\",\"runtimeType\":\"node-agent\",\"nodeId\":\"n\",\"tenantId\":0,\"timestamp\":1,\"payload\":{\"commandId\":\"c\",\"command\":\"explode\"}}",
            // NODE_AGENT_REGISTER 缺 hostname
            "{\"type\":\"NODE_AGENT_REGISTER\",\"msgId\":\"x9\",\"runtimeType\":\"node-agent\",\"nodeId\":\"n\",\"tenantId\":0,\"timestamp\":1,\"payload\":{\"agentVersion\":\"0.1.0\",\"env\":{\"gpus\":[]}}}",
            // COMPONENT_STATUS 缺 status
            "{\"type\":\"COMPONENT_STATUS\",\"msgId\":\"x10\",\"runtimeType\":\"node-agent\",\"nodeId\":\"n\",\"tenantId\":0,\"timestamp\":1,\"payload\":{\"componentId\":\"1\",\"role\":\"model-inference-worker\",\"name\":\"w\"}}"
    };

    @Test
    void validSamplesMatchSchema() throws Exception {
        JsonSchema schema = loadSchema();
        for (String sample : VALID_SAMPLES) {
            var errors = schema.validate(MAPPER.readTree(sample));
            assertTrue(errors.isEmpty(), () -> "schema violations: " + errors + " for " + sample);
        }
    }

    @Test
    void invalidSamplesAreRejected() throws Exception {
        JsonSchema schema = loadSchema();
        for (String sample : INVALID_SAMPLES) {
            var errors = schema.validate(MAPPER.readTree(sample));
            assertFalse(errors.isEmpty(), () -> "expected rejection but passed: " + sample);
        }
    }

    @Test
    void envelopeRoundTrip() throws Exception {
        String json = "{\"type\":\"TASK_PROGRESS\",\"msgId\":\"m9\",\"taskId\":\"t1\","
                + "\"runtimeType\":\"model-trainer\",\"nodeId\":\"n1\",\"tenantId\":1,"
                + "\"timestamp\":1730000000008,\"payload\":{\"phase\":\"train\",\"progress\":42}}";

        WsEnvelope envelope = MAPPER.readValue(json, WsEnvelope.class);
        assertEquals(WsMessageType.TASK_PROGRESS, envelope.type());
        assertEquals(WsRuntimeType.MODEL_TRAINER, envelope.runtimeType());
        assertEquals("t1", envelope.taskId());

        String serialized = MAPPER.writeValueAsString(envelope);
        WsEnvelope again = MAPPER.readValue(serialized, WsEnvelope.class);
        assertEquals(envelope.msgId(), again.msgId());
        assertEquals(WsMessageType.TASK_PROGRESS, again.type());
    }
}
