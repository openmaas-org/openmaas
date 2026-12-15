/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 来源图片抓取安全边界与解码校验。 */
class ImageSourceFetcherTest {

    private final ImageSourceFetcher fetcher = new ImageSourceFetcher();

    @Test
    void rejectsLoopbackAndPrivateAddresses() {
        assertThrows(IllegalArgumentException.class, () -> fetcher.fetch("http://127.0.0.1/image.png"));
        assertThrows(IllegalArgumentException.class, () -> fetcher.fetch("http://192.0.2.10/image.png"));
        assertThrows(IllegalArgumentException.class, () -> fetcher.fetch("file:///etc/passwd"));
    }

    @Test
    void decodesPngAndRejectsSvg() throws Exception {
        BufferedImage image = new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);

        ImageSourceFetcher.FetchedImage decoded = fetcher.decodeImage(out.toByteArray());
        assertEquals("image/png", decoded.contentType());
        assertEquals(8, decoded.width());
        assertEquals(6, decoded.height());

        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes();
        assertThrows(IllegalArgumentException.class, () -> fetcher.decodeImage(svg));
    }
}
