package com.logiflow.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreatePartnerRequest(
    @NotBlank(message = "name is required")
    @Size(max = 150, message = "name must not exceed 150 characters")
    String name,

    @NotBlank(message = "contactEmail is required")
    @Email(message = "contactEmail must be a valid email address")
    @Size(max = 255, message = "contactEmail must not exceed 255 characters")
    String contactEmail
) {
}
