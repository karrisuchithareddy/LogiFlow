package com.logiflow.service;

import com.logiflow.entity.ShipmentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ShipmentRowValidationResult(
    boolean valid,
    String shipmentId,
    String origin,
    String destination,
    BigDecimal weight,
    LocalDate shipmentDate,
    ShipmentStatus status,
    List<String> errors
) {
    public static ShipmentRowValidationResult validResult(
        String shipmentId,
        String origin,
        String destination,
        BigDecimal weight,
        LocalDate shipmentDate,
        ShipmentStatus status
    ) {
        return new ShipmentRowValidationResult(
            true,
            shipmentId,
            origin,
            destination,
            weight,
            shipmentDate,
            status,
            List.of()
        );
    }

    public static ShipmentRowValidationResult invalidResult(String shipmentId, List<String> errors) {
        return new ShipmentRowValidationResult(
            false,
            shipmentId,
            null,
            null,
            null,
            null,
            null,
            List.copyOf(errors)
        );
    }

    public String combinedErrorMessage() {
        String joined = String.join("; ", errors);
        return joined.length() > 500 ? joined.substring(0, 497) + "..." : joined;
    }
}
