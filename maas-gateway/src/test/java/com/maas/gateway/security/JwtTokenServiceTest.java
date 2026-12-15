package com.maas.gateway.security;

import com.maas.gateway.config.AuthProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** JwtTokenService 单测。 */
class JwtTokenServiceTest {

    private JwtTokenService service() {
        AuthProperties props = new AuthProperties();
        props.setSecret("unit-test-secret-please-change-32bytes");
        props.setExpireSeconds(60);
        props.setDefaultTenantId(7L);
        return new JwtTokenService(props);
    }

    @Test
    @DisplayName("签发后可校验并解析租户")
    void issueAndParse() {
        JwtTokenService jwt = service();
        String token = jwt.issue("alice");
        Claims claims = jwt.parse(token);
        assertEquals("alice", claims.getSubject());
        assertEquals(7, claims.get("tenantId", Number.class).longValue());
    }

    @Test
    @DisplayName("篡改 token 校验失败")
    void tamperedTokenRejected() {
        JwtTokenService jwt = service();
        String token = jwt.issue("alice");
        assertThrows(JwtException.class, () -> jwt.parse(token + "x"));
    }
}
