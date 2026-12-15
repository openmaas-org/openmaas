/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 来源图片抓取器（P0：公开直连，无代理）。
 *
 * <p>仅允许 http/https、80/443 公网地址；禁止 loopback、私网、链路本地和云元数据地址。
 * HTML 页面只提取 og:image/twitter:image，不执行脚本；图片二进制按魔数解码校验。</p>
 */
@Component
public class ImageSourceFetcher {

    /** 图片最大字节数。 */
    public static final int MAX_IMAGE_BYTES = 20 * 1024 * 1024;
    /** HTML 最大字节数。 */
    private static final int MAX_HTML_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);
    private static final Pattern OG_IMAGE = Pattern.compile(
            "(?is)<meta\\s+[^>]*(?:property|name)\\s*=\\s*[\"'](?:og:image(?::url)?|twitter:image)[\"']"
                    + "[^>]*content\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern OG_IMAGE_REVERSED = Pattern.compile(
            "(?is)<meta\\s+[^>]*content\\s*=\\s*[\"']([^\"']+)[\"'][^>]*"
                    + "(?:property|name)\\s*=\\s*[\"'](?:og:image(?::url)?|twitter:image)[\"']");

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** 抓取结果。 */
    public record FetchedImage(byte[] data, String contentType, Integer width, Integer height) {
    }

    /**
     * 抓取来源 URL 的来源对照图。
     *
     * @param sourceUrl 来源网页或直接图片 URL
     * @return 校验后的图片
     */
    public FetchedImage fetch(String sourceUrl) {
        URI uri = validateUrl(sourceUrl);
        return fetch(uri, 0, true);
    }

    /** 递归抓取；限制重定向链和 HTML→图片跳转。 */
    private FetchedImage fetch(URI uri, int redirects, boolean allowHtml) {
        if (redirects > MAX_REDIRECTS) {
            throw new IllegalArgumentException("来源重定向次数过多");
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "image/webp,image/png,image/jpeg,text/html;q=0.8")
                .header("User-Agent", "MaaS-ImageGen/1.0 (source reference import)")
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                int status = response.statusCode();
                if (status >= 300 && status < 400) {
                    String location = response.headers().firstValue("Location")
                            .orElseThrow(() -> new IllegalArgumentException("来源重定向缺少 Location"));
                    URI next = validateUrl(uri.resolve(location).toString());
                    return fetch(next, redirects + 1, allowHtml);
                }
                if (status < 200 || status >= 300) {
                    throw new IllegalArgumentException("来源返回 HTTP " + status);
                }
                String contentType = response.headers().firstValue("Content-Type")
                        .orElse("").toLowerCase(Locale.ROOT);
                boolean html = contentType.contains("text/html");
                byte[] bytes = readLimited(body, html ? MAX_HTML_BYTES : MAX_IMAGE_BYTES);
                if (html || looksLikeHtml(bytes)) {
                    if (!allowHtml) {
                        throw new IllegalArgumentException("来源不是图片");
                    }
                    String imageUrl = extractMetaImage(bytes);
                    if (imageUrl == null || imageUrl.isBlank()) {
                        throw new IllegalArgumentException("来源页面未找到 og:image/twitter:image");
                    }
                    URI imageUri = validateUrl(uri.resolve(imageUrl.trim()).toString());
                    return fetch(imageUri, redirects + 1, false);
                }
                return decodeImage(bytes);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("来源抓取被中断", ex);
        } catch (IOException ex) {
            throw new IllegalArgumentException("来源抓取失败: " + ex.getMessage(), ex);
        }
    }

    /**
     * 校验并解码上传/抓取的图片。
     *
     * @param bytes 图片字节
     * @return 图片信息
     */
    public FetchedImage decodeImage(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("来源对照图为空");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("来源对照图超过 20 MiB");
        }
        String type = detectType(bytes);
        if (type == null) {
            throw new IllegalArgumentException("仅支持 JPEG/PNG/WebP 图片");
        }
        Integer width = null;
        Integer height = null;
        if (!"image/webp".equals(type)) {
            try {
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
                if (image == null) {
                    throw new IllegalArgumentException("图片解码失败");
                }
                width = image.getWidth();
                height = image.getHeight();
            } catch (IOException ex) {
                throw new IllegalArgumentException("图片解码失败", ex);
            }
        }
        return new FetchedImage(bytes, type, width, height);
    }

    /** 按魔数识别图片类型，拒绝 SVG/GIF/伪装内容。 */
    private static String detectType(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b.length >= 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8
                && (b[2] & 0xff) == 0xff) {
            return "image/jpeg";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    /** 是否为 HTML（兼容错误 Content-Type）。 */
    private static boolean looksLikeHtml(byte[] bytes) {
        int limit = Math.min(bytes.length, 512);
        String head = new String(bytes, 0, limit, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        return head.startsWith("<!doctype html") || head.startsWith("<html")
                || head.contains("<head") || head.contains("<meta");
    }

    /** 提取 og:image/twitter:image，兼容属性顺序。 */
    private static String extractMetaImage(byte[] bytes) {
        String html = new String(bytes, StandardCharsets.UTF_8);
        Matcher matcher = OG_IMAGE.matcher(html);
        if (matcher.find()) {
            return matcher.group(1);
        }
        matcher = OG_IMAGE_REVERSED.matcher(html);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 限长读取，避免超大响应拖垮内存。 */
    private static byte[] readLimited(InputStream input, int max) throws IOException {
        byte[] chunk = new byte[8192];
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            total += read;
            if (total > max) {
                throw new IllegalArgumentException("来源内容超过大小限制");
            }
            out.write(chunk, 0, read);
        }
        return out.toByteArray();
    }

    /** URL 安全校验：协议、端口、主机解析与私网拦截。 */
    private static URI validateUrl(String value) {
        URI uri;
        try {
            uri = URI.create(value == null ? "" : value.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("来源 URL 格式非法", ex);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("来源仅支持 http/https");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("来源 URL 不允许携带用户信息");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("来源 URL 缺少主机名");
        }
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            throw new IllegalArgumentException("来源仅允许 80/443 端口");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.equals("localhost") || host.endsWith(".local")) {
            throw new IllegalArgumentException("来源主机不允许访问");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isBlocked(address)) {
                    throw new IllegalArgumentException("来源主机解析到受限地址");
                }
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("来源主机无法解析", ex);
        }
        return uri;
    }

    /** 私网/保留地址判定。 */
    private static boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            int first = raw[0] & 0xff;
            int second = raw[1] & 0xff;
            return first == 0 || first == 127 || first >= 224
                    || (first == 169 && second == 254)
                    || (first == 100 && second >= 64 && second <= 127);
        }
        return raw.length == 16 && (raw[0] & 0xfe) == 0xfc;
    }
}
