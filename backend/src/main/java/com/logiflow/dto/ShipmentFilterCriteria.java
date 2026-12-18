package com.logiflow.dto;

import com.logiflow.entity.ShipmentStatus;

import java.time.LocalDate;

public record ShipmentFilterCriteria(
    String shipmentId,
    ShipmentStatus status,
    String origin,
    String destination,
    LocalDate dateFrom,
    LocalDate dateTo
) {
}
