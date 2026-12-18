package com.logiflow.security;

import com.logiflow.config.JwtProperties;
import com.logiflow.entity.UserRole;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String VALID_SECRET = "logiflow-test-jwt-secret-key-with-at-least-32-bytes";
    private static final String OTHER_SECRET = "another-different-jwt-secret-key-at-least-32-bytes";

    private JwtProperties properties(String secret, long expirationMs) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setExpirationMs(expirationMs);
        return props;
    }

    @Test
    void rejectsMissingOrShortJwtSecret() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC);

        assertThatThrownBy(() -> new JwtService(properties("", 3600000L), clock))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("JWT_SECRET");

        assertThatThrownBy(() -> new JwtService(properties("short-secret-under-32-bytes", 3600000L), clock))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("32 bytes");
    }

    @Test
    void generatesAndValidatesTokenForPlatformAdminAndPartnerUsers() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties(VALID_SECRET, 3600000L), clock);

        String adminToken = jwtService.generateToken(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null);
        JwtClaims adminClaims = jwtService.parseAndValidateToken(adminToken);

        assertThat(adminClaims.userId()).isEqualTo(1L);
        assertThat(adminClaims.email()).isEqualTo("admin@logiflow.example");
        assertThat(adminClaims.role()).isEqualTo(UserRole.PLATFORM_ADMIN);
        assertThat(adminClaims.partnerId()).isNull();

        String partnerToken = jwtService.generateToken(42L, "ops@partner.example", UserRole.PARTNER_USER, 7L);
        JwtClaims partnerClaims = jwtService.parseAndValidateToken(partnerToken);

        assertThat(partnerClaims.userId()).isEqualTo(42L);
        assertThat(partnerClaims.email()).isEqualTo("ops@partner.example");
        assertThat(partnerClaims.role()).isEqualTo(UserRole.PARTNER_USER);
        assertThat(partnerClaims.partnerId()).isEqualTo(7L);
    }

    @Test
    void rejectsExpiredToken() {
        Instant issuedAt = Instant.parse("2026-12-14T12:00:00Z");
        JwtService issuingService = new JwtService(
            properties(VALID_SECRET, 60_000L),
            Clock.fixed(issuedAt, ZoneOffset.UTC)
        );
        String token = issuingService.generateToken(10L, "user@partner.example", UserRole.PARTNER_ADMIN, 3L);

        JwtService expiredClockService = new JwtService(
            properties(VALID_SECRET, 60_000L),
            Clock.fixed(issuedAt.plusSeconds(61), ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> expiredClockService.parseAndValidateToken(token))
            .isInstanceOf(InvalidJwtException.class)
            .hasMessageContaining("invalid or expired");
    }

    @Test
    void rejectsTokenSignedWithDifferentKey() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC);
        JwtService otherService = new JwtService(properties(OTHER_SECRET, 3600000L), clock);
        JwtService verifierService = new JwtService(properties(VALID_SECRET, 3600000L), clock);

        String foreignToken = otherService.generateToken(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        assertThatThrownBy(() -> verifierService.parseAndValidateToken(foreignToken))
            .isInstanceOf(InvalidJwtException.class);
    }

    @Test
    void rejectsTokenWithMissingOrInconsistentRequiredClaims() {
        Instant now = Instant.parse("2026-12-14T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties(VALID_SECRET, 3600000L), clock);
        SecretKey key = Keys.hmacShaKeyFor(VALID_SECRET.getBytes(StandardCharsets.UTF_8));

        // Missing userId claim
        String missingUserId = Jwts.builder()
            .subject("user@logiflow.example")
            .claim("role", UserRole.PLATFORM_ADMIN.name())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(300)))
            .signWith(key, Jwts.SIG.HS256)
            .compact();

        assertThatThrownBy(() -> jwtService.parseAndValidateToken(missingUserId))
            .isInstanceOf(InvalidJwtException.class)
            .hasMessageContaining("userId");

        // Missing expiration claim
        String missingExpiration = Jwts.builder()
            .subject("user@logiflow.example")
            .claim("userId", 1L)
            .claim("role", UserRole.PLATFORM_ADMIN.name())
            .issuedAt(Date.from(now))
            .signWith(key, Jwts.SIG.HS256)
            .compact();

        assertThatThrownBy(() -> jwtService.parseAndValidateToken(missingExpiration))
            .isInstanceOf(InvalidJwtException.class);

        // PARTNER_USER without partnerId claim
        String partnerWithoutPartnerId = Jwts.builder()
            .subject("partner@logiflow.example")
            .claim("userId", 2L)
            .claim("role", UserRole.PARTNER_USER.name())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(300)))
            .signWith(key, Jwts.SIG.HS256)
            .compact();

        assertThatThrownBy(() -> jwtService.parseAndValidateToken(partnerWithoutPartnerId))
            .isInstanceOf(InvalidJwtException.class)
            .hasMessageContaining("inconsistent");
    }
}
