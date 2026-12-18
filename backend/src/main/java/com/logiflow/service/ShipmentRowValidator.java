package com.logiflow.service;

import com.logiflow.entity.ShipmentStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ShipmentRowValidator {

    private static final int MAX_SHIPMENT_ID_LENGTH = 100;
    private static final int MAX_LOCATION_LENGTH = 120;
    private static final int MAX_WEIGHT_INTEGER_DIGITS = 9;
    private static final int MAX_WEIGHT_SCALE = 3;
    private static final DateTimeFormatter STRICT_DATE_FORMATTER =
        DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    public ShipmentRowValidationResult validate(ParsedCsvRow row) {
        Map<String, String> mapped = row.mappedValues();
        List<String> errors = new ArrayList<>();

        String rawShipmentId = trimToNull(mapped.get("shipment_id"));
        String normalizedShipmentId = null;
        if (rawShipmentId == null) {
            errors.add("shipment_id is required.");
        } else if (rawShipmentId.length() > MAX_SHIPMENT_ID_LENGTH) {
            errors.add("shipment_id must not exceed " + MAX_SHIPMENT_ID_LENGTH + " characters.");
            normalizedShipmentId = rawShipmentId.substring(0, MAX_SHIPMENT_ID_LENGTH).toUpperCase(Locale.ROOT);
        } else {
            normalizedShipmentId = rawShipmentId.toUpperCase(Locale.ROOT);
        }

        String origin = trimToNull(mapped.get("origin"));
        if (origin == null) {
            errors.add("origin is required.");
        } else if (origin.length() > MAX_LOCATION_LENGTH) {
            errors.add("origin must not exceed " + MAX_LOCATION_LENGTH + " characters.");
        }

        String destination = trimToNull(mapped.get("destination"));
        if (destination == null) {
            errors.add("destination is required.");
        } else if (destination.length() > MAX_LOCATION_LENGTH) {
            errors.add("destination must not exceed " + MAX_LOCATION_LENGTH + " characters.");
        }

        BigDecimal weight = validateWeight(trimToNull(mapped.get("weight")), errors);
        LocalDate shipmentDate = validateShipmentDate(trimToNull(mapped.get("shipment_date")), errors);
        ShipmentStatus status = validateStatus(trimToNull(mapped.get("status")), errors);

        if (!errors.isEmpty()) {
            return ShipmentRowValidationResult.invalidResult(normalizedShipmentId, errors);
        }

        return ShipmentRowValidationResult.validResult(
            normalizedShipmentId,
            origin,
            destination,
            weight,
            shipmentDate,
            status
        );
    }

    private BigDecimal validateWeight(String rawWeight, List<String> errors) {
        if (rawWeight == null) {
            errors.add("weight is required.");
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(rawWeight);
            if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add("weight must be greater than zero.");
                return null;
            }
            BigDecimal stripped = parsed.stripTrailingZeros();
            if (stripped.scale() > MAX_WEIGHT_SCALE) {
                errors.add("weight must have at most " + MAX_WEIGHT_SCALE + " decimal places.");
                return null;
            }
            int integerDigits = stripped.precision() - Math.max(0, stripped.scale());
            if (integerDigits > MAX_WEIGHT_INTEGER_DIGITS) {
                errors.add("weight exceeds maximum supported precision.");
                return null;
            }
            return stripped.setScale(MAX_WEIGHT_SCALE, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException ex) {
            errors.add("weight must be a valid positive number.");
            return null;
        }
    }

    private LocalDate validateShipmentDate(String rawDate, List<String> errors) {
        if (rawDate == null) {
            errors.add("shipment_date is required.");
            return null;
        }
        try {
            return LocalDate.parse(rawDate, STRICT_DATE_FORMATTER);
        } catch (DateTimeParseException ex) {
            errors.add("shipment_date must be a valid date in yyyy-MM-dd format.");
            return null;
        }
    }

    private ShipmentStatus validateStatus(String rawStatus, List<String> errors) {
        if (rawStatus == null) {
            errors.add("status is required.");
            return null;
        }
        try {
            return ShipmentStatus.valueOf(rawStatus.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            errors.add("status must be one of CREATED, IN_TRANSIT, DELIVERED, CANCELLED.");
            return null;
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
