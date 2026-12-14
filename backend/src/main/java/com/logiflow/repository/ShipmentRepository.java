package com.logiflow.repository;

import com.logiflow.entity.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<Shipment, Long> {

    Optional<Shipment> findByPartnerIdAndShipmentId(Long partnerId, String shipmentId);

    boolean existsByPartnerIdAndShipmentId(Long partnerId, String shipmentId);
}
