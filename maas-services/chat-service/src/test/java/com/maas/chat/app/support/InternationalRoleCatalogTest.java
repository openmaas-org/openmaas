/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 新增国际角色完整性测试。 */
class InternationalRoleCatalogTest {

    private static final List<String> NEW_ROLES = List.of(
            "restorer-it", "water-nl", "pianist-pl", "curator-tr", "roaster-vi",
            "glass-cz", "mobility-se", "furniture-dk", "marine-no",
            "culture-fa", "choir-ua", "museum-el", "botanist-bg",
            "editor-cy", "digital-et", "food-eu", "ecology-kk", "architect-lv",
            "textile-bn", "architect-ca", "forest-fi", "heritage-hu", "ecology-ro",
            "folk-sk", "outdoor-sl", "mountain-sq", "editor-ur", "himalaya-ne",
            "agri-mr", "cinema-te", "museum-he", "craft-hi", "food-th",
            "textile-ku", "publishing-lb", "wine-sr");

    @Test
    void newRolesHaveCardSpecPolicyAndNativeVoice() {
        assertEquals(48, RoleCatalog.all().size());
        for (String code : NEW_ROLES) {
            RoleCard card = RoleCatalog.find(code).orElseThrow();
            assertNotNull(card.voiceId(), code);
            assertFalse(card.nativeLanguage().isBlank(), code);
            assertNotNull(ChatRoleSpecs.roleSpec(code), code);
            assertNotNull(ChatRoleSpecs.languagePolicy(code), code);
            assertTrue(card.systemPrompt().contains("Do not speak Chinese"), code);
        }
    }
}
