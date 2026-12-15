package com.maas.image.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ImageRefs 归一化测试。 */
class ImageRefsTest {

    @Test
    void stripsHostAndTag() {
        assertEquals("private/0/app",
                ImageRefs.repositoryOf("registry.example.com:15000/private/0/app:v0.0.0"));
    }

    @Test
    void keepsRelativePath() {
        assertEquals("private/0/app", ImageRefs.repositoryOf("private/0/app:v1"));
        assertEquals("private/0/app", ImageRefs.repositoryOf("private/0/app"));
    }

    @Test
    void stripsLocalhostHost() {
        assertEquals("library/nginx", ImageRefs.repositoryOf("localhost:5000/library/nginx"));
    }

    @Test
    void keepsDigestLikePathUntouched() {
        assertEquals("private/0/app", ImageRefs.repositoryOf("registry.example.com:15000/private/0/app"));
    }
}
