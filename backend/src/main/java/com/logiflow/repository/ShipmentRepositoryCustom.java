package com.logiflow.repository;

import com.logiflow.dto.ShipmentFilterCriteria;
import com.logiflow.dto.ShipmentResponse;

import java.util.List;

public interface ShipmentRepositoryCustom {

    List<ShipmentResponse> findFilteredShipmentsByPartner(Long partnerId, ShipmentFilterCriteria criteria);
}
