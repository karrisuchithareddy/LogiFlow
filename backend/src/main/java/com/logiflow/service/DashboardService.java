package com.logiflow.service;

import com.logiflow.dto.DashboardSummaryResponse;
import com.logiflow.dto.ShipmentStatusCount;
import com.logiflow.dto.UploadJobAggregateProjection;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    private static final int RECENT_UPLOAD_LIMIT = 5;

    private final TenantAuthorizationService tenantAuthorizationService;
    private final ShipmentRepository shipmentRepository;
    private final UploadJobRepository uploadJobRepository;

    public DashboardService(
        TenantAuthorizationService tenantAuthorizationService,
        ShipmentRepository shipmentRepository,
        UploadJobRepository uploadJobRepository
    ) {
        this.tenantAuthorizationService = tenantAuthorizationService;
        this.shipmentRepository = shipmentRepository;
        this.uploadJobRepository = uploadJobRepository;
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getSummary() {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();

        Map<ShipmentStatus, Long> shipmentsByStatus = new EnumMap<>(ShipmentStatus.class);
        for (ShipmentStatus status : ShipmentStatus.values()) {
            shipmentsByStatus.put(status, 0L);
        }

        long totalShipments = 0L;
        List<ShipmentStatusCount> statusCounts = shipmentRepository.countShipmentsByStatusForPartner(partnerId);
        if (statusCounts != null) {
            for (ShipmentStatusCount statusCount : statusCounts) {
                if (statusCount.status() != null) {
                    long count = statusCount.count();
                    shipmentsByStatus.put(statusCount.status(), count);
                    totalShipments += count;
                }
            }
        }

        UploadJobAggregateProjection jobMetrics = uploadJobRepository.aggregateUploadJobMetricsForPartner(partnerId);
        if (jobMetrics == null) {
            jobMetrics = new UploadJobAggregateProjection(0L, 0L, 0L, 0L, 0L);
        }

        List<UploadJobSummaryResponse> recentUploads = uploadJobRepository.findSummariesByPartnerId(
            partnerId,
            PageRequest.of(0, RECENT_UPLOAD_LIMIT)
        );
        if (recentUploads == null) {
            recentUploads = List.of();
        }

        return new DashboardSummaryResponse(
            totalShipments,
            Collections.unmodifiableMap(shipmentsByStatus),
            jobMetrics.totalUploadJobs(),
            jobMetrics.completedUploadJobs(),
            jobMetrics.completedWithErrorsUploadJobs(),
            jobMetrics.failedUploadJobs(),
            jobMetrics.totalRejectedRecords(),
            recentUploads
        );
    }
}
