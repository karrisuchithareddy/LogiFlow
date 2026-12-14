package com.logiflow.dto;

public record FieldValidationError(
    String field,
    String message
) {
}
