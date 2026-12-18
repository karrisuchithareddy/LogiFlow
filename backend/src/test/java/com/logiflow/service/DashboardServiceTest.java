package com.logiflow.service;

import com.logiflow.dto.DashboardSummaryResponse;
import com.logiflow.dto.ShipmentStatusCount;
import com.logiflow.dto.UploadJobAggregateProjection;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UserRole;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock
    private ShipmentRepository shipmentRepository;

    @Mock
    private UploadJobRepository uploadJobRepository;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private DashboardService createService() {
        return new DashboardService(tenantAuthorizationService, shipmentRepository, uploadJobRepository);
    }

    private void authenticateAs(Long userId, UserRole role, Long partnerId) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(
            userId,
            "user" + userId + "@logiflow.example",
            null,
            role,
            partnerId,
            true
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @Test
    void aggregatesPartnerMetricsAcrossStatusesAndUploadJobs() {
        authenticateAs(20L, UserRole.PARTNER_ADMIN, 5L);

        when(shipmentRepository.countShipmentsByStatusForPartner(5L)).thenReturn(List.of(
            new ShipmentStatusCount(ShipmentStatus.CREATED, 4L),
            new ShipmentStatusCount(ShipmentStatus.DELIVERED, 6L)
        ));
        when(uploadJobRepository.aggregateUploadJobMetricsForPartner(5L)).thenReturn(
            new UploadJobAggregateProjection(5L, 2L, 1L, 1L, 7L)
        );
        UploadJobSummaryResponse recent = new UploadJobSummaryResponse(
            105L,
            5L,
            "latest.csv",
            FileStatus.COMPLETED,
            5,
            5,
            0,
            0,
            Instant.parse("2026-12-18T12:00:00Z"),
            Instant.parse("2026-12-18T12:01:00Z")
        );
        when(uploadJobRepository.findSummariesByPartnerId(5L, PageRequest.of(0, 5)))
            .thenReturn(List.of(recent));

        DashboardSummaryResponse summary = createService().getSummary();

        assertThat(summary.totalShipments()).isEqualTo(10L);
        assertThat(summary.shipmentsByStatus())
            .containsEntry(ShipmentStatus.CREATED, 4L)
            .containsEntry(ShipmentStatus.IN_TRANSIT, 0L)
            .containsEntry(ShipmentStatus.DELIVERED, 6L)
            .containsEntry(ShipmentStatus.CANCELLED, 0L);
        assertThat(summary.totalUploadJobs()).isEqualTo(5L);
        assertThat(summary.completedUploadJobs()).isEqualTo(2L);
        assertThat(summary.completedWithErrorsUploadJobs()).isEqualTo(1L);
        assertThat(summary.failedUploadJobs()).isEqualTo(1L);
        assertThat(summary.totalRejectedRecords()).isEqualTo(7L);
        assertThat(summary.recentUploadActivity()).containsExactly(recent);
    }

    @Test
    void returnsZeroedMetricsOnEmptyDatasetAndDeniesPlatformAdmin() {
        DashboardService service = createService();

        authenticateAs(20L, UserRole.PARTNER_USER, 8L);
        when(shipmentRepository.countShipmentsByStatusForPartner(8L)).thenReturn(List.of());
        when(uploadJobRepository.aggregateUploadJobMetricsForPartner(8L)).thenReturn(
            new UploadJobAggregateProjection(0L, 0L, 0L, 0L, 0L)
        );
        when(uploadJobRepository.findSummariesByPartnerId(8L, PageRequest.of(0, 5))).thenReturn(List.of());

        DashboardSummaryResponse emptySummary = service.getSummary();
        assertThat(emptySummary.totalShipments()).isZero();
        assertThat(emptySummary.shipmentsByStatus().values()).containsOnly(0L);
        assertThat(emptySummary.totalUploadJobs()).isZero();
        assertThat(emptySummary.totalRejectedRecords()).isZero();
        assertThat(emptySummary.recentUploadActivity()).isEmpty();

        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);
        assertThatThrownBy(service::getSummary).isInstanceOf(AccessDeniedException.class);
    }
}
