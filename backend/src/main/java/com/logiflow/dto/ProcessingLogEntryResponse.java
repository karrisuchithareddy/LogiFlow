package com.logiflow.dto;

import com.logiflow.entity.LogLevel;

import java.time.Instant;

public record ProcessingLogEntryResponse(
    Long id,
    LogLevel logLevel,
    String message,
    Instant createdAt
) {
}
