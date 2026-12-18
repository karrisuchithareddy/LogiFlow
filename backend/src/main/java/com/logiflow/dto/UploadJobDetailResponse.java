package com.logiflow.dto;

import com.logiflow.entity.FileStatus;

import java.time.Instant;
import java.util.List;

public record UploadJobDetailResponse(
    Long id,
    Long partnerId,
    String originalFilename,
    FileStatus fileStatus,
    Integer totalRecords,
    Integer validRecords,
    Integer rejectedRecords,
    Integer duplicateRecords,
    Instant createdAt,
    Instant completedAt,
    String summaryMessage,
    List<ProcessingLogEntryResponse> processingLogs
) {
}
