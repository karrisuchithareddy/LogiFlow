package com.logiflow.dto;

import com.logiflow.entity.UserRole;

public record AuthenticatedUserResponse(
    Long id,
    String email,
    UserRole role,
    Long partnerId
) {
}
