/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** 图片去 EXIF、缩放与缩略图生成（JPEG/PNG）。 */
@Service
public class ChatImageProcessor {

    private static final int MAX_FULL = 1600;
    private static final int MAX_THUMB = 480;

    /**
     * 处理图片。
     *
     * @param bytes       原图
     * @param contentType 内容类型
     * @return 处理后图片
     */
    public Processed process(byte[] bytes, String contentType) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "不支持的图片格式（仅 JPEG/PNG）");
            }
            boolean png = contentType != null && contentType.toLowerCase().contains("png");
            BufferedImage full = scale(source, MAX_FULL, png);
            byte[] fullBytes = write(full, png ? "png" : "jpg");
            BufferedImage thumb = scale(source, MAX_THUMB, false);
            byte[] thumbBytes = write(thumb, "jpg");
            return new Processed(fullBytes, png ? "image/png" : "image/jpeg",
                    thumbBytes, "image/jpeg", full.getWidth(), full.getHeight());
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "图片处理失败");
        }
    }

    private BufferedImage scale(BufferedImage source, int max, boolean alpha) {
        int width = source.getWidth();
        int height = source.getHeight();
        double ratio = Math.min(1.0, (double) max / Math.max(width, height));
        int targetW = Math.max(1, (int) Math.round(width * ratio));
        int targetH = Math.max(1, (int) Math.round(height * ratio));
        BufferedImage target = new BufferedImage(targetW, targetH,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            if (!alpha) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, targetW, targetH);
            }
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, targetW, targetH, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private byte[] write(BufferedImage image, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, out)) {
            throw new IllegalStateException("no image writer for " + format);
        }
        return out.toByteArray();
    }

    /** 处理结果。 */
    public record Processed(byte[] fullBytes, String fullContentType,
                            byte[] thumbnailBytes, String thumbnailContentType,
                            int width, int height) {
    }
}
