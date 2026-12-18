package com.logiflow.service;

import com.logiflow.entity.ShipmentStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShipmentRowValidatorTest {

    private final ShipmentRowValidator validator = new ShipmentRowValidator();

    private ParsedCsvRow row(String id, String origin, String dest, String weight, String date, String status) {
        return new ParsedCsvRow(
            2L,
            List.of(id, origin, dest, weight, date, status),
            Map.of(
                "shipment_id", id,
                "origin", origin,
                "destination", dest,
                "weight", weight,
                "shipment_date", date,
                "status", status
            )
        );
    }

    @Test
    void validatesAndNormalizesValidShipmentRow() {
        ShipmentRowValidationResult result = validator.validate(
            row("  shp-1001 ", "  DEL ", " BOM  ", " 12.5 ", " 2026-12-18 ", " in_transit ")
        );

        assertThat(result.valid()).isTrue();
        assertThat(result.shipmentId()).isEqualTo("SHP-1001");
        assertThat(result.origin()).isEqualTo("DEL");
        assertThat(result.destination()).isEqualTo("BOM");
        assertThat(result.weight()).isEqualByComparingTo(new BigDecimal("12.500"));
        assertThat(result.shipmentDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(result.status()).isEqualTo(ShipmentStatus.IN_TRANSIT);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void rejectsMissingShipmentIdBlankOriginAndBlankDestination() {
        ShipmentRowValidationResult missingId = validator.validate(
            row("   ", "DEL", "BOM", "5.0", "2026-12-18", "CREATED")
        );
        assertThat(missingId.valid()).isFalse();
        assertThat(missingId.shipmentId()).isNull();
        assertThat(missingId.errors()).anyMatch(e -> e.contains("shipment_id"));

        ShipmentRowValidationResult blankOrigin = validator.validate(
            row("SHP-2", " ", "BOM", "5.0", "2026-12-18", "CREATED")
        );
        assertThat(blankOrigin.valid()).isFalse();
        assertThat(blankOrigin.errors()).anyMatch(e -> e.contains("origin"));

        ShipmentRowValidationResult blankDest = validator.validate(
            row("SHP-3", "DEL", "", "5.0", "2026-12-18", "CREATED")
        );
        assertThat(blankDest.valid()).isFalse();
        assertThat(blankDest.errors()).anyMatch(e -> e.contains("destination"));
    }

    @Test
    void rejectsInvalidZeroAndNegativeWeightsIncludingNanAndInfinity() {
        for (String badWeight : List.of("NaN", "Infinity", "-Infinity", "abc", "12.3456", "0", "-1.25")) {
            ShipmentRowValidationResult result = validator.validate(
                row("SHP-4", "DEL", "BOM", badWeight, "2026-12-18", "CREATED")
            );
            assertThat(result.valid()).as("weight=%s should be invalid", badWeight).isFalse();
            assertThat(result.errors()).anyMatch(e -> e.contains("weight"));
        }
    }

    @Test
    void rejectsInvalidDatesAndUnsupportedStatus() {
        for (String badDate : List.of("2026-02-30", "18-12-2026", "not-a-date", "")) {
            ShipmentRowValidationResult result = validator.validate(
                row("SHP-5", "DEL", "BOM", "5.0", badDate, "CREATED")
            );
            assertThat(result.valid()).as("date=%s should be invalid", badDate).isFalse();
            assertThat(result.errors()).anyMatch(e -> e.contains("shipment_date"));
        }

        ShipmentRowValidationResult badStatus = validator.validate(
            row("SHP-6", "DEL", "BOM", "5.0", "2026-12-18", "UNKNOWN_STATUS")
        );
        assertThat(badStatus.valid()).isFalse();
        assertThat(badStatus.errors()).anyMatch(e -> e.contains("status"));
    }

    @Test
    void collectsAllValidationErrorsInSingleRow() {
        ShipmentRowValidationResult result = validator.validate(
            row("", "", "", "-10", "2026-99-99", "BAD")
        );

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).hasSize(6);
        assertThat(result.combinedErrorMessage())
            .contains("shipment_id")
            .contains("origin")
            .contains("destination")
            .contains("weight")
            .contains("shipment_date")
            .contains("status");
    }
}
