package com.logiflow.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
    @NotBlank(message = "email is required")
    @Email(message = "email must be a valid email address")
    String email,

    @NotBlank(message = "password is required")
    String password
) {
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=[PROTECTED]]";
    }
}
