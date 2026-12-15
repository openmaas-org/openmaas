package com.maas.image.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SpecDependencies 测试。 */
class SpecDependenciesTest {

    private final SpecDependencies deps = new SpecDependencies();

    @Test
    void extractsRepositoryTagDigest() {
        String spec = "{\"spec\":{\"baseImage\":\"public/engine/ollama:latest\","
                + "\"baseImageDigest\":\"sha256:remote\"}}";
        SpecDependencies.Deps d = deps.extract(spec);
        assertEquals("public/engine/ollama", d.repository());
        assertEquals("latest", d.tag());
        assertEquals("sha256:remote", d.digest());
    }

    @Test
    void rewritesBaseDigestInsideSpec() throws Exception {
        String spec = "{\"spec\":{\"baseImage\":\"public/engine/ollama:latest\","
                + "\"baseImageDigest\":\"sha256:remote\"},\"kind\":\"ImageSpec\"}";
        String out = SpecDependencies.withBaseDigest(spec, "sha256:local");
        assertTrue(out.contains("sha256:local"));
        assertTrue(!out.contains("sha256:remote"));
        assertTrue(out.contains("\"kind\":\"ImageSpec\""));
        assertEquals("sha256:local", deps.extract(out).digest());
    }

    @Test
    void rewritesBaseDigestAtRootWhenNoSpecNode() throws Exception {
        String out = SpecDependencies.withBaseDigest("{\"baseImage\":\"x/y:latest\"}", "sha256:l");
        assertTrue(out.contains("\"baseImageDigest\":\"sha256:l\""));
    }
}
