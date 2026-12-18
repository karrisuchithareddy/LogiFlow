package com.logiflow.service;

import com.logiflow.dto.ProcessingLogEntryResponse;
import com.logiflow.dto.UploadJobDetailResponse;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.dto.UploadRejectionResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UploadQueryServiceTest {

    @Mock
    private UploadJobRepository uploadJobRepository;

    @Mock
    private ValidationErrorRepository validationErrorRepository;

    @Mock
    private ProcessingLogRepository processingLogRepository;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private UploadQueryService createService() {
        return new UploadQueryService(
            tenantAuthorizationService,
            uploadJobRepository,
            validationErrorRepository,
            processingLogRepository
        );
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
    void listsPartnerUploadsGetsDetailAndReturnsRejections() {
        authenticateAs(20L, UserRole.PARTNER_USER, 5L);

        UploadJobSummaryResponse jobSummary = new UploadJobSummaryResponse(
            101L,
            5L,
            "daily.csv",
            FileStatus.COMPLETED_WITH_ERRORS,
            4,
            2,
            2,
            1,
            Instant.parse("2026-12-18T10:00:00Z"),
            Instant.parse("2026-12-18T10:01:00Z")
        );
        List<ProcessingLogEntryResponse> logs = List.of(
            new ProcessingLogEntryResponse(1L, LogLevel.INFO, "Processing started", Instant.parse("2026-12-18T10:00:10Z"))
        );
        List<UploadRejectionResponse> rejections = List.of(
            new UploadRejectionResponse(11L, 101L, 3, "SHIP_BAD", "weight must be greater than 0.", Instant.parse("2026-12-18T10:00:20Z")),
            new UploadRejectionResponse(12L, 101L, 4, "SHIP001", "Duplicate shipment_id in CSV upload.", Instant.parse("2026-12-18T10:00:21Z"))
        );

        when(uploadJobRepository.findSummariesByPartnerId(5L, Pageable.unpaged())).thenReturn(List.of(jobSummary));
        when(uploadJobRepository.findSummaryByIdAndPartnerId(101L, 5L)).thenReturn(Optional.of(jobSummary));
        when(processingLogRepository.findEntriesByUploadJobId(101L)).thenReturn(logs);
        when(validationErrorRepository.findRejectionsByUploadJobId(101L)).thenReturn(rejections);

        UploadQueryService service = createService();

        assertThat(service.listUploads()).containsExactly(jobSummary);

        UploadJobDetailResponse detail = service.getUploadDetail(101L);
        assertThat(detail.id()).isEqualTo(101L);
        assertThat(detail.summaryMessage()).contains("4 records").contains("2 persisted").contains("2 rejected").contains("1 duplicates");
        assertThat(detail.processingLogs()).containsExactlyElementsOf(logs);

        assertThat(service.getUploadRejections(101L)).containsExactlyElementsOf(rejections);
    }

    @Test
    void returnsNotFoundForCrossPartnerOrMissingUploadJobAndDeniesPlatformAdmin() {
        UploadQueryService service = createService();

        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);
        assertThatThrownBy(service::listUploads).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getUploadDetail(101L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getUploadRejections(101L)).isInstanceOf(AccessDeniedException.class);

        authenticateAs(20L, UserRole.PARTNER_USER, 5L);
        when(uploadJobRepository.findSummaryByIdAndPartnerId(901L, 5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getUploadDetail(901L))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Upload job not found.");
        assertThatThrownBy(() -> service.getUploadRejections(901L))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Upload job not found.");

        verifyNoInteractions(validationErrorRepository, processingLogRepository);
    }
}
