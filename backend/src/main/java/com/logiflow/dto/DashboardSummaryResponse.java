package com.logiflow.dto;

import com.logiflow.entity.ShipmentStatus;

import java.util.List;
import java.util.Map;

public record DashboardSummaryResponse(
    long totalShipments,
    Map<ShipmentStatus, Long> shipmentsByStatus,
    long totalUploadJobs,
    long completedUploadJobs,
    long completedWithErrorsUploadJobs,
    long failedUploadJobs,
    long totalRejectedRecords,
    List<UploadJobSummaryResponse> recentUploadActivity
) {
}
