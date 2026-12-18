package com.logiflow.security;

import com.logiflow.config.JwtProperties;
import com.logiflow.entity.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Service
@EnableConfigurationProperties(JwtProperties.class)
public class JwtService {

    public static final int MIN_SECRET_BYTES = 32;
    private static final String CLAIM_USER_ID = "userId";
    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_PARTNER_ID = "partnerId";

    private final SecretKey signingKey;
    private final long expirationMs;
    private final Clock clock;

    public JwtService(JwtProperties jwtProperties, Clock clock) {
        String rawSecret = jwtProperties.getSecret();
        if (rawSecret == null || rawSecret.isBlank()) {
            throw new IllegalStateException(
                "JWT_SECRET environment variable must be configured with at least 32 bytes."
            );
        }
        byte[] keyBytes = rawSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                "JWT_SECRET must be at least 32 bytes for HS256 signing."
            );
        }
        if (jwtProperties.getExpirationMs() <= 0) {
            throw new IllegalStateException("app.jwt.expiration-ms must be greater than 0.");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = jwtProperties.getExpirationMs();
        this.clock = clock;
    }

    public String generateToken(Long userId, String email, UserRole role, Long partnerId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId must be positive.");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank.");
        }
        if (role == null) {
            throw new IllegalArgumentException("role must not be null.");
        }
        validateRoleAndPartnerClaim(role, partnerId);

        Instant now = Instant.now(clock);
        Instant expiresAt = now.plusMillis(expirationMs);

        var builder = Jwts.builder()
            .subject(email)
            .claim(CLAIM_USER_ID, userId)
            .claim(CLAIM_ROLE, role.name())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiresAt))
            .signWith(signingKey, Jwts.SIG.HS256);

        if (partnerId != null) {
            builder.claim(CLAIM_PARTNER_ID, partnerId);
        }
        return builder.compact();
    }

    public JwtClaims parseAndValidateToken(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidJwtException("JWT token is missing.");
        }

        Claims claims;
        try {
            claims = Jwts.parser()
                .verifyWith(signingKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidJwtException("JWT token is invalid or expired.", ex);
        }

        String email = claims.getSubject();
        if (email == null || email.isBlank()) {
            throw new InvalidJwtException("JWT token is missing required subject claim.");
        }
        if (claims.getIssuedAt() == null || claims.getExpiration() == null) {
            throw new InvalidJwtException("JWT token is missing required timestamp claims.");
        }

        Long userId = extractPositiveLongClaim(claims, CLAIM_USER_ID, true);
        UserRole role = extractRoleClaim(claims);
        Long partnerId = extractPositiveLongClaim(claims, CLAIM_PARTNER_ID, false);

        try {
            validateRoleAndPartnerClaim(role, partnerId);
        } catch (IllegalArgumentException ex) {
            throw new InvalidJwtException("JWT token has inconsistent role and partner claims.", ex);
        }

        return new JwtClaims(userId, email, role, partnerId);
    }

    public long getExpirationMs() {
        return expirationMs;
    }

    private UserRole extractRoleClaim(Claims claims) {
        Object rawRole = claims.get(CLAIM_ROLE);
        if (!(rawRole instanceof String roleName) || roleName.isBlank()) {
            throw new InvalidJwtException("JWT token is missing required role claim.");
        }
        try {
            return UserRole.valueOf(roleName);
        } catch (IllegalArgumentException ex) {
            throw new InvalidJwtException("JWT token contains an unsupported role claim.", ex);
        }
    }

    private Long extractPositiveLongClaim(Claims claims, String claimName, boolean required) {
        Object rawValue = claims.get(claimName);
        if (rawValue == null) {
            if (required) {
                throw new InvalidJwtException("JWT token is missing required claim: " + claimName);
            }
            return null;
        }
        if (rawValue instanceof Number number) {
            long value = number.longValue();
            if (value <= 0) {
                throw new InvalidJwtException("JWT claim must be positive: " + claimName);
            }
            return value;
        }
        throw new InvalidJwtException("JWT claim has invalid numeric type: " + claimName);
    }

    private void validateRoleAndPartnerClaim(UserRole role, Long partnerId) {
        if (role == UserRole.PLATFORM_ADMIN && partnerId != null) {
            throw new IllegalArgumentException("PLATFORM_ADMIN must not carry a partnerId claim.");
        }
        if ((role == UserRole.PARTNER_ADMIN || role == UserRole.PARTNER_USER) && partnerId == null) {
            throw new IllegalArgumentException(role + " requires a partnerId claim.");
        }
    }
}
