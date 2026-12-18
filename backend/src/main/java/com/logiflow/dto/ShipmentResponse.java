package com.logiflow.dto;

import com.logiflow.entity.ShipmentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ShipmentResponse(
    Long id,
    Long partnerId,
    Long uploadJobId,
    String shipmentId,
    String origin,
    String destination,
    BigDecimal weight,
    LocalDate shipmentDate,
    ShipmentStatus status,
    Instant createdAt,
    Instant updatedAt
) {
}
