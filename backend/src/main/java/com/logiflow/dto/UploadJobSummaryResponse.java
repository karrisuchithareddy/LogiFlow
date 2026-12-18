package com.logiflow.dto;

import com.logiflow.entity.FileStatus;

import java.time.Instant;

public record UploadJobSummaryResponse(
    Long id,
    Long partnerId,
    String originalFilename,
    FileStatus fileStatus,
    Integer totalRecords,
    Integer validRecords,
    Integer rejectedRecords,
    Integer duplicateRecords,
    Instant createdAt,
    Instant completedAt
) {
}
