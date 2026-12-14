package com.logiflow.entity;

import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class EntityModelTest {

    @Test
    void shipmentEntityEnforcesUniquePartnerIdAndShipmentIdConstraint() {
        Table tableAnnotation = Shipment.class.getAnnotation(Table.class);
        assertThat(tableAnnotation).isNotNull();
        assertThat(tableAnnotation.name()).isEqualTo("shipments");

        UniqueConstraint[] constraints = tableAnnotation.uniqueConstraints();
        assertThat(constraints).hasSize(1);
        assertThat(constraints[0].name()).isEqualTo("uk_shipments_partner_shipment_id");
        assertThat(Arrays.asList(constraints[0].columnNames()))
            .containsExactly("partner_id", "shipment_id");
    }

    @Test
    void uploadJobInitializesZeroCounters() {
        Partner partner = new Partner("Acme Logistics", "ACME_01", "ops@acme.example");
        UploadJob job = new UploadJob(partner, "shipments.csv", FileStatus.QUEUED);

        assertThat(job.getTotalRecords()).isZero();
        assertThat(job.getValidRecords()).isZero();
        assertThat(job.getRejectedRecords()).isZero();
        assertThat(job.getDuplicateRecords()).isZero();
        assertThat(job.getFileStatus()).isEqualTo(FileStatus.QUEUED);
    }

    @Test
    void shipmentStoresPartnerAndShipmentIdCleanly() {
        Partner partner = new Partner("Acme Logistics", "ACME_01", "ops@acme.example");
        UploadJob job = new UploadJob(partner, "batch.csv", FileStatus.PROCESSING);
        Shipment shipment = new Shipment(
            partner,
            job,
            "SHP-1001",
            "DEL",
            "BOM",
            new BigDecimal("12.500"),
            LocalDate.of(2026, 12, 13),
            ShipmentStatus.CREATED
        );

        assertThat(shipment.getShipmentId()).isEqualTo("SHP-1001");
        assertThat(shipment.getPartner()).isSameAs(partner);
        assertThat(shipment.getWeight()).isEqualByComparingTo("12.500");
    }
}
