package com.logiflow.security;

import com.logiflow.entity.UserRole;

public record JwtClaims(
    Long userId,
    String email,
    UserRole role,
    Long partnerId
) {
}
