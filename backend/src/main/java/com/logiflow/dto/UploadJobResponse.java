package com.logiflow.dto;

import com.logiflow.entity.FileStatus;
import com.logiflow.entity.UploadJob;

import java.time.Instant;

public record UploadJobResponse(
    Long id,
    Long partnerId,
    String originalFilename,
    FileStatus fileStatus,
    Integer totalRecords,
    Integer validRecords,
    Integer rejectedRecords,
    Integer duplicateRecords,
    Instant createdAt
) {
    public static UploadJobResponse fromEntity(UploadJob job) {
        return new UploadJobResponse(
            job.getId(),
            job.getPartner().getId(),
            job.getOriginalFilename(),
            job.getFileStatus(),
            job.getTotalRecords(),
            job.getValidRecords(),
            job.getRejectedRecords(),
            job.getDuplicateRecords(),
            job.getCreatedAt()
        );
    }
}
