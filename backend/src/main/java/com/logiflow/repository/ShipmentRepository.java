package com.logiflow.repository;

import com.logiflow.dto.ShipmentResponse;
import com.logiflow.dto.ShipmentStatusCount;
import com.logiflow.entity.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<Shipment, Long>, ShipmentRepositoryCustom {

    Optional<Shipment> findByPartnerIdAndShipmentId(Long partnerId, String shipmentId);

    boolean existsByPartnerIdAndShipmentId(Long partnerId, String shipmentId);

    @Query("""
        SELECT new com.logiflow.dto.ShipmentResponse(
            s.id,
            s.partner.id,
            s.uploadJob.id,
            s.shipmentId,
            s.origin,
            s.destination,
            s.weight,
            s.shipmentDate,
            s.status,
            s.createdAt,
            s.updatedAt
        )
        FROM Shipment s
        WHERE s.id = :id AND s.partner.id = :partnerId
        """)
    Optional<ShipmentResponse> findProjectedByIdAndPartnerId(
        @Param("id") Long id,
        @Param("partnerId") Long partnerId
    );

    @Query("""
        SELECT new com.logiflow.dto.ShipmentStatusCount(s.status, COUNT(s))
        FROM Shipment s
        WHERE s.partner.id = :partnerId
        GROUP BY s.status
        """)
    List<ShipmentStatusCount> countShipmentsByStatusForPartner(@Param("partnerId") Long partnerId);
}
