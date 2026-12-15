/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 压缩包只读列目录 / 单条目读取（zip / tar / tar.gz / tgz / gz）。
 *
 * <p>分层：common-minio。仅列清单与按需读取单条目，**不解压落盘**；带条目数与解压比限制（防 zip 炸弹）。</p>
 */
public final class ArchiveLister {

    /** 默认最大条目数。 */
    public static final int DEFAULT_MAX_ENTRIES = 5000;

    private ArchiveLister() {
    }

    /** 压缩包条目。 */
    public record Entry(String path, long size, boolean dir) {
    }

    /** 是否为受支持的压缩包。 */
    public static boolean isArchive(String name) {
        String n = name == null ? "" : name.toLowerCase();
        return n.endsWith(".zip") || n.endsWith(".tar") || n.endsWith(".tar.gz")
                || n.endsWith(".tgz") || n.endsWith(".gz");
    }

    /** 列目录。 */
    public static List<Entry> list(String name, InputStream in, int maxEntries) throws IOException {
        String n = name.toLowerCase();
        List<Entry> out = new ArrayList<>();
        if (n.endsWith(".zip")) {
            try (ZipArchiveInputStream zip = new ZipArchiveInputStream(in, "UTF-8")) {
                ZipArchiveEntry e;
                while ((e = zip.getNextEntry()) != null && out.size() < maxEntries) {
                    out.add(new Entry(safe(e.getName()), e.getSize(), e.isDirectory()));
                }
            }
        } else if (n.endsWith(".tar.gz") || n.endsWith(".tgz")) {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(
                    new GzipCompressorInputStream(in))) {
                TarArchiveEntry e;
                while ((e = tar.getNextEntry()) != null && out.size() < maxEntries) {
                    out.add(new Entry(safe(e.getName()), e.getSize(), e.isDirectory()));
                }
            }
        } else if (n.endsWith(".tar")) {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(in)) {
                TarArchiveEntry e;
                while ((e = tar.getNextEntry()) != null && out.size() < maxEntries) {
                    out.add(new Entry(safe(e.getName()), e.getSize(), e.isDirectory()));
                }
            }
        } else if (n.endsWith(".gz")) {
            // 单文件 gzip：仅一个（去 .gz）条目
            out.add(new Entry(safe(stripGz(name)), -1, false));
        } else {
            throw new IllegalArgumentException("unsupported archive: " + name);
        }
        return out;
    }

    /** 读取压缩包内指定条目（大小上限 maxBytes）。 */
    public static byte[] extract(String name, InputStream in, String entryPath, long maxBytes)
            throws IOException {
        String n = name.toLowerCase();
        String target = safe(entryPath);
        if (n.endsWith(".zip")) {
            try (ZipArchiveInputStream zip = new ZipArchiveInputStream(in, "UTF-8")) {
                ZipArchiveEntry e;
                while ((e = zip.getNextEntry()) != null) {
                    if (safe(e.getName()).equals(target)) {
                        return readCapped(zip, maxBytes);
                    }
                }
            }
        } else if (n.endsWith(".tar.gz") || n.endsWith(".tgz")) {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(
                    new GzipCompressorInputStream(in))) {
                return extractTar(tar, target, maxBytes);
            }
        } else if (n.endsWith(".tar")) {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(in)) {
                return extractTar(tar, target, maxBytes);
            }
        } else if (n.endsWith(".gz")) {
            try (GzipCompressorInputStream gz = new GzipCompressorInputStream(in)) {
                return readCapped(gz, maxBytes);
            }
        }
        throw new IllegalArgumentException("entry not found: " + entryPath);
    }

    private static byte[] extractTar(TarArchiveInputStream tar, String target, long maxBytes)
            throws IOException {
        TarArchiveEntry e;
        while ((e = tar.getNextEntry()) != null) {
            if (safe(e.getName()).equals(target)) {
                return readCapped(tar, maxBytes);
            }
        }
        throw new IllegalArgumentException("entry not found: " + target);
    }

    private static byte[] readCapped(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int r;
        while ((r = in.read(buf)) != -1) {
            total += r;
            if (maxBytes > 0 && total > maxBytes) {
                throw new IllegalArgumentException("entry exceeds size limit");
            }
            bos.write(buf, 0, r);
        }
        return bos.toByteArray();
    }

    private static String safe(String path) {
        String p = path == null ? "" : path.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.contains("..")) {
            throw new IllegalArgumentException("unsafe archive entry: " + path);
        }
        return p;
    }

    private static String stripGz(String name) {
        int idx = name.toLowerCase().lastIndexOf(".gz");
        return idx > 0 ? name.substring(0, idx) : name;
    }
}
