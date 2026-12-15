/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.port.TrainerCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 超参配方校验器（ADR-0014 / D5、D6）。 */
class RecipeHyperparamValidatorTest {

    private static final String SCHEMA = """
            {"trainers":[
              {"id":"hf-peft-fsdp","methods":["lora","qlora","full"],
               "hyperparams":{
                 "learning_rate":{"type":"number","minimum":1e-6,"maximum":1.0},
                 "num_train_epochs":{"type":"integer","minimum":1,"maximum":100},
                 "optimizer":{"type":"enum","enum":["adamw_torch","adafactor"]},
                 "target_modules":{"type":"array","items":"string","minItems":1,"maxItems":8},
                 "resume_required":{"type":"string","required":true},
                 "lora_r":{"type":"integer","minimum":1,"maximum":256,"visibleWhen":{"field":"method","in":["lora","qlora"]}}
               }}
            ]}""";

    private final ObjectMapper om = new ObjectMapper();
    private final TrainerCatalog catalog = () -> {
        try {
            return List.of(om.readTree(om.readTree(SCHEMA).path("trainers").get(0).toString()));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    };

    private RecipeHyperparamValidator validator(boolean strict) {
        return new RecipeHyperparamValidator(catalog, om, strict);
    }

    @Test
    void acceptsValidHyperparams() {
        assertThatCode(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("learning_rate", 0.0002, "num_train_epochs", 3,
                        "optimizer", "adamw_torch", "target_modules", List.of("q_proj"),
                        "lora_r", 8, "resume_required", "latest"))).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnknownKeyWhenStrict() {
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("nope", 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.TRAINING_HYPERPARAM_INVALID);
    }

    @Test
    void allowsUnknownKeyWhenLoose() {
        assertThatCode(() -> validator(false).validate("hf-peft-fsdp", "lora",
                Map.of("nope", 1, "resume_required", "latest")))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsOutOfRange() {
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("learning_rate", 10.0)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsInvalidEnum() {
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("optimizer", "sgd")))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsNonStringArrayItem() {
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("target_modules", List.of(1, 2))))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsInapplicableViewWhen() {
        // lora_r 只适用于 lora/qlora；method=full 时提供则拒绝
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "full",
                Map.of("lora_r", 8)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void rejectsMissingRequiredWithoutDefault() {
        assertThatThrownBy(() -> validator(true).validate("hf-peft-fsdp", "lora",
                Map.of("learning_rate", 0.0002)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void skipsWhenNoSchemaOrRecipe() {
        assertThatCode(() -> validator(true).validate("unknown-trainer", "lora", Map.of("x", 1)))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator(true).validate(null, "unknown-method", Map.of("x", 1)))
                .doesNotThrowAnyException();
    }

    @Test
    void errorCodeIsHyperparamInvalid() {
        BizException ex = (BizException) org.junit.jupiter.api.Assertions.assertThrows(
                BizException.class, () -> validator(true).validate("hf-peft-fsdp", "lora",
                        Map.of("num_train_epochs", 1.5)));
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TRAINING_HYPERPARAM_INVALID);
    }
}
