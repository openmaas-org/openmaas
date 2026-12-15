package com.maas.compress.app.service;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** 日志脱敏：凭据、对象存储 URI 与常见敏感本地路径。 */
@Component
public class CompressionLogRedactor {

    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)\\b(token|password|passwd|secret|authorization|api[_-]?key)\\b\\s*[:=]\\s*[^\\s,;]+");
    private static final Pattern OBJECT_URI = Pattern.compile("\\bs3://[^\\s]+");
    private static final Pattern LOCAL_PATH = Pattern.compile("(?<![\\w])(/(?:home|root|tmp|mnt)/[^\\s]+)");

    /** 脱敏单行日志。 */
    public String redact(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String value = CREDENTIAL.matcher(message).replaceAll("$1=***");
        value = OBJECT_URI.matcher(value).replaceAll("s3://***");
        value = LOCAL_PATH.matcher(value).replaceAll("[path]");
        return value.length() > 8000 ? value.substring(0, 8000) : value;
    }
}
