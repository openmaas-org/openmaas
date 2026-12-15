package com.maas.artifact.app.dto;

/** 公开预检项；status 为 PASS/WARN/FAIL。 */
public record PublicPreflightCheck(String code, String status, String message) {
}
