/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.common.core.exception.BizException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 图片处理单元测试。 */
class ChatImageProcessorTest {

    private final ChatImageProcessor processor = new ChatImageProcessor();

    @Test
    void jpegIsScaledAndThumbnailGenerated() throws Exception {
        byte[] source = image(2000, 1000, "jpg", false);

        ChatImageProcessor.Processed result = processor.process(source, "image/jpeg");

        assertEquals("image/jpeg", result.fullContentType());
        assertEquals("image/jpeg", result.thumbnailContentType());
        assertEquals(1600, result.width());
        assertEquals(800, result.height());
        BufferedImage full = ImageIO.read(new ByteArrayInputStream(result.fullBytes()));
        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(result.thumbnailBytes()));
        assertEquals(1600, full.getWidth());
        assertEquals(800, full.getHeight());
        assertEquals(480, thumb.getWidth());
        assertEquals(240, thumb.getHeight());
    }

    @Test
    void smallPngKeepsSizeAndUsesJpegThumbnail() throws Exception {
        byte[] source = image(800, 600, "png", true);

        ChatImageProcessor.Processed result = processor.process(source, "image/png");

        assertEquals("image/png", result.fullContentType());
        assertEquals("image/jpeg", result.thumbnailContentType());
        assertEquals(800, result.width());
        assertEquals(600, result.height());
        assertArrayEquals(new byte[]{(byte) 0x89, 'P', 'N', 'G'},
                java.util.Arrays.copyOf(result.fullBytes(), 4));
        assertEquals(480, ImageIO.read(new ByteArrayInputStream(result.thumbnailBytes())).getWidth());
    }

    @Test
    void invalidImageIsRejected() {
        assertThrows(BizException.class,
                () -> processor.process("not-an-image".getBytes(), "image/png"));
    }

    @Test
    void alphaPngIsAccepted() throws Exception {
        byte[] source = image(100, 100, "png", true);

        ChatImageProcessor.Processed result = processor.process(source, "image/png");

        assertTrue(result.fullBytes().length > 0);
        assertTrue(result.thumbnailBytes().length > 0);
    }

    private byte[] image(int width, int height, String format, boolean alpha) throws Exception {
        BufferedImage image = new BufferedImage(width, height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(alpha ? new Color(255, 0, 0, 80) : Color.BLUE);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
