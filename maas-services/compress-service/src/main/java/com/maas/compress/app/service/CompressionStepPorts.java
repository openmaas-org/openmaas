package com.maas.compress.app.service;

import java.util.List;
import java.util.Set;

/** 步骤端口类型约定：用于边兼容性校验与前端/模板提示。 */
public final class CompressionStepPorts {

    private CompressionStepPorts() {
    }

    /** 步骤输入端口。 */
    public static List<String> inputs(String stepType) {
        return switch (normalize(stepType)) {
            case "TRANSFORM" -> List.of("model", "calibration");
            case "EVALUATE" -> List.of("checkpoint");
            case "GATE" -> List.of("eval_report");
            case "REGISTER" -> List.of("artifact");
            default -> List.of();
        };
    }

    /** 步骤输出端口。 */
    public static List<String> outputs(String stepType) {
        return switch (normalize(stepType)) {
            case "TRANSFORM" -> List.of("checkpoint");
            case "EVALUATE" -> List.of("eval_report");
            case "GATE" -> List.of("gate_report", "artifact_ref");
            case "REGISTER" -> List.of("registered_artifact");
            default -> List.of();
        };
    }

    /** 判断上游步骤类型能否连接下游步骤类型。 */
    public static boolean compatible(String fromType, String toType) {
        String from = normalize(fromType);
        String to = normalize(toType);
        if ("TRANSFORM".equals(to)) {
            return "TRANSFORM".equals(from);
        }
        if ("EVALUATE".equals(to)) {
            return "TRANSFORM".equals(from);
        }
        if ("GATE".equals(to)) {
            return "EVALUATE".equals(from) || "TRANSFORM".equals(from);
        }
        if ("REGISTER".equals(to)) {
            return Set.of("TRANSFORM", "EVALUATE", "GATE").contains(from);
        }
        return false;
    }

    private static String normalize(String type) {
        return type == null ? "" : type.trim().toUpperCase();
    }
}
