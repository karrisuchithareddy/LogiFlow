package com.logiflow.service;

import com.logiflow.dto.ShipmentFilterCriteria;
import com.logiflow.dto.ShipmentResponse;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.exception.InvalidQueryFilterException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

@Service
public class ShipmentQueryService {

    private static final int MAX_SHIPMENT_ID_FILTER_LENGTH = 100;
    private static final int MAX_LOCATION_FILTER_LENGTH = 120;

    private final TenantAuthorizationService tenantAuthorizationService;
    private final ShipmentRepository shipmentRepository;

    public ShipmentQueryService(
        TenantAuthorizationService tenantAuthorizationService,
        ShipmentRepository shipmentRepository
    ) {
        this.tenantAuthorizationService = tenantAuthorizationService;
        this.shipmentRepository = shipmentRepository;
    }

    @Transactional(readOnly = true)
    public List<ShipmentResponse> listShipments(
        String shipmentId,
        String status,
        String origin,
        String destination,
        LocalDate dateFrom,
        LocalDate dateTo
    ) {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();

        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new InvalidQueryFilterException("dateFrom cannot be after dateTo.");
        }

        String normalizedShipmentId = normalizeFilter(shipmentId, "shipmentId", MAX_SHIPMENT_ID_FILTER_LENGTH);
        ShipmentStatus parsedStatus = parseStatus(status);
        String normalizedOrigin = normalizeFilter(origin, "origin", MAX_LOCATION_FILTER_LENGTH);
        String normalizedDestination = normalizeFilter(destination, "destination", MAX_LOCATION_FILTER_LENGTH);

        ShipmentFilterCriteria criteria = new ShipmentFilterCriteria(
            normalizedShipmentId,
            parsedStatus,
            normalizedOrigin,
            normalizedDestination,
            dateFrom,
            dateTo
        );

        return shipmentRepository.findFilteredShipmentsByPartner(partnerId, criteria);
    }

    @Transactional(readOnly = true)
    public ShipmentResponse getShipmentById(Long id) {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();
        if (id == null || id <= 0) {
            throw new ResourceNotFoundException("Shipment not found.");
        }
        return shipmentRepository.findProjectedByIdAndPartnerId(id, partnerId)
            .orElseThrow(() -> new ResourceNotFoundException("Shipment not found."));
    }

    private String normalizeFilter(String raw, String fieldName, int maxLength) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new InvalidQueryFilterException(
                fieldName + " filter must not exceed " + maxLength + " characters."
            );
        }
        return trimmed;
    }

    private ShipmentStatus parseStatus(String rawStatus) {
        if (rawStatus == null) {
            return null;
        }
        String trimmed = rawStatus.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return ShipmentStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryFilterException(
                "Invalid status filter. Allowed values: CREATED, IN_TRANSIT, DELIVERED, CANCELLED."
            );
        }
    }
}
