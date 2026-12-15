/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Registry v2 客户端：manifest/digest/blob。 */
class HttpRegistryClientTest {

    @Test
    void getManifestAndDigestAndBlob() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://reg");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpRegistryClient client = new HttpRegistryClient(builder.build(), "http://reg");

        server.expect(requestTo("http://reg/v2/maas/demo/manifests/v1"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"schemaVersion\":2}",
                        MediaType.parseMediaType("application/vnd.oci.image.manifest.v1+json"))
                        .header("Docker-Content-Digest", "sha256:abc"));
        server.expect(requestTo("http://reg/v2/maas/demo/manifests/v1"))
                .andExpect(method(HttpMethod.HEAD))
                .andRespond(withSuccess().header("Docker-Content-Digest", "sha256:def"));
        server.expect(requestTo("http://reg/v2/maas/demo/blobs/sha256:cfg"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_OCTET_STREAM));

        var manifest = client.getManifest("maas/demo", "v1").orElseThrow();
        assertEquals("sha256:abc", manifest.digest());
        assertTrue(manifest.mediaType().contains("oci.image.manifest"));
        assertEquals("sha256:def", client.resolveDigest("maas/demo", "v1").orElseThrow());
        assertEquals(2, client.getBlob("maas/demo", "sha256:cfg").orElseThrow().length);

        server.verify();
    }
}
