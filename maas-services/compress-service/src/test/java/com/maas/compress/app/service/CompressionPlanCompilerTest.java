/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.domain.entity.CompressionPlanStep;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Plan 编译器测试：线性兼容与 DAG 校验。 */
class CompressionPlanCompilerTest {

    private final CompressionPlanCompiler compiler = new CompressionPlanCompiler();

    @Test
    void validLinearPlanPasses() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "linear", 1L, null, 2L, List.of(
                step("prune", "TRANSFORM", "prune"),
                step("quantize", "TRANSFORM", "gptq")), List.of());
        assertDoesNotThrow(() -> compiler.validateDefinition(request));
    }

    @Test
    void validDagWithGateAndRegisterPasses() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("prune", "TRANSFORM", "prune"),
                step("eval", "EVALUATE", null),
                step("gate", "GATE", null),
                step("register", "REGISTER", null)), List.of(
                edge("prune", "eval"), edge("eval", "gate"), edge("gate", "register")));
        assertDoesNotThrow(() -> compiler.validateDefinition(request));
    }

    @Test
    void duplicateStepKeyRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "linear", 1L, null, 2L, List.of(
                step("same", "TRANSFORM", "awq"),
                step("same", "TRANSFORM", "gptq")), List.of());
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void cycleRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("a", "TRANSFORM", "awq"), step("b", "GATE", null)),
                List.of(edge("a", "b"), edge("b", "a")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void multipleRootsRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("a", "TRANSFORM", "awq"), step("b", "TRANSFORM", "gptq"),
                step("c", "GATE", null)), List.of(edge("a", "b")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void incompatiblePortEdgeRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("a", "TRANSFORM", "awq"), step("b", "REGISTER", null),
                step("c", "TRANSFORM", "gptq")),
                List.of(edge("a", "b"), edge("b", "c")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void unknownStepTypeRejectedForRun() {
        CompressionPlanStep step = new CompressionPlanStep(1L, 0L, 2L, "x", "UNKNOWN",
                null, "x", "{}", "{}", "{}", null);
        assertThrows(BizException.class, () -> compiler.validateForRun(List.of(step), List.of()));
    }


    @Test
    void transformWithMultiplePredecessorsRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("a", "TRANSFORM", "awq"), step("b", "TRANSFORM", "gptq"),
                step("c", "TRANSFORM", "prune")),
                List.of(edge("a", "c"), edge("b", "c")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void registerWithMultiplePredecessorsNeedsSourceKey() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("a", "TRANSFORM", "awq"), step("b", "TRANSFORM", "gptq"),
                step("register", "REGISTER", null)),
                List.of(edge("a", "register"), edge("b", "register")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    @Test
    void registerWithMultiplePredecessorsAndSourceKeyPasses() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("root", "TRANSFORM", "prune"), step("a", "TRANSFORM", "awq"),
                step("b", "TRANSFORM", "gptq"),
                new CompressionPlanCreateRequest.Step("register", "REGISTER", null,
                        "register", Map.of("sourceStepKey", "b"))),
                List.of(edge("root", "a"), edge("root", "b"),
                        edge("a", "register"), edge("b", "register")));
        assertDoesNotThrow(() -> compiler.validateDefinition(request));
    }

    @Test
    void nonTransformRootRejected() {
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "dag", 1L, null, 2L, List.of(
                step("gate", "GATE", null), step("register", "REGISTER", null)),
                List.of(edge("gate", "register")));
        assertThrows(BizException.class, () -> compiler.validateDefinition(request));
    }

    private static CompressionPlanCreateRequest.Step step(String key, String type, String subtype) {
        return new CompressionPlanCreateRequest.Step(key, type, subtype, key, Map.of());
    }

    private static CompressionPlanCreateRequest.Edge edge(String from, String to) {
        return new CompressionPlanCreateRequest.Edge(from, to, "always");
    }
}
