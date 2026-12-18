package com.logiflow.dto;

public record LoginResponse(
    String accessToken,
    String tokenType,
    long expiresInSeconds,
    AuthenticatedUserResponse user
) {
}
