package com.logiflow.service;

import com.logiflow.dto.ProcessingLogEntryResponse;
import com.logiflow.dto.UploadJobDetailResponse;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.dto.UploadRejectionResponse;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UploadQueryService {

    private final TenantAuthorizationService tenantAuthorizationService;
    private final UploadJobRepository uploadJobRepository;
    private final ValidationErrorRepository validationErrorRepository;
    private final ProcessingLogRepository processingLogRepository;

    public UploadQueryService(
        TenantAuthorizationService tenantAuthorizationService,
        UploadJobRepository uploadJobRepository,
        ValidationErrorRepository validationErrorRepository,
        ProcessingLogRepository processingLogRepository
    ) {
        this.tenantAuthorizationService = tenantAuthorizationService;
        this.uploadJobRepository = uploadJobRepository;
        this.validationErrorRepository = validationErrorRepository;
        this.processingLogRepository = processingLogRepository;
    }

    @Transactional(readOnly = true)
    public List<UploadJobSummaryResponse> listUploads() {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();
        return uploadJobRepository.findSummariesByPartnerId(partnerId, Pageable.unpaged());
    }

    @Transactional(readOnly = true)
    public UploadJobDetailResponse getUploadDetail(Long uploadJobId) {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();
        UploadJobSummaryResponse summary = requireOwnedUploadJob(uploadJobId, partnerId);
        List<ProcessingLogEntryResponse> logs = processingLogRepository.findEntriesByUploadJobId(summary.id());
        return new UploadJobDetailResponse(
            summary.id(),
            summary.partnerId(),
            summary.originalFilename(),
            summary.fileStatus(),
            summary.totalRecords(),
            summary.validRecords(),
            summary.rejectedRecords(),
            summary.duplicateRecords(),
            summary.createdAt(),
            summary.completedAt(),
            buildSummaryMessage(summary),
            logs
        );
    }

    @Transactional(readOnly = true)
    public List<UploadRejectionResponse> getUploadRejections(Long uploadJobId) {
        Long partnerId = tenantAuthorizationService.requirePartnerMember();
        UploadJobSummaryResponse summary = requireOwnedUploadJob(uploadJobId, partnerId);
        return validationErrorRepository.findRejectionsByUploadJobId(summary.id());
    }

    private UploadJobSummaryResponse requireOwnedUploadJob(Long uploadJobId, Long partnerId) {
        if (uploadJobId == null || uploadJobId <= 0) {
            throw new ResourceNotFoundException("Upload job not found.");
        }
        return uploadJobRepository.findSummaryByIdAndPartnerId(uploadJobId, partnerId)
            .orElseThrow(() -> new ResourceNotFoundException("Upload job not found."));
    }

    private String buildSummaryMessage(UploadJobSummaryResponse summary) {
        int total = summary.totalRecords() != null ? summary.totalRecords() : 0;
        int valid = summary.validRecords() != null ? summary.validRecords() : 0;
        int rejected = summary.rejectedRecords() != null ? summary.rejectedRecords() : 0;
        int duplicates = summary.duplicateRecords() != null ? summary.duplicateRecords() : 0;

        return switch (summary.fileStatus()) {
            case QUEUED -> "Upload job is queued for processing.";
            case PROCESSING -> "Upload job is currently processing.";
            case COMPLETED -> "Processed " + total + " records; " + valid + " valid shipments persisted.";
            case COMPLETED_WITH_ERRORS ->
                "Processed " + total + " records: " + valid + " persisted, " + rejected
                    + " rejected (" + duplicates + " duplicates).";
            case FAILED -> "Upload job processing failed.";
        };
    }
}
