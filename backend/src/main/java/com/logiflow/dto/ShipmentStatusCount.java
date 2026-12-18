package com.logiflow.dto;

import com.logiflow.entity.ShipmentStatus;

public record ShipmentStatusCount(
    ShipmentStatus status,
    long count
) {
}
