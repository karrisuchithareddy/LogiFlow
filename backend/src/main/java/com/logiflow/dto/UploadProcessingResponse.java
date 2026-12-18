package com.logiflow.dto;

import com.logiflow.entity.FileStatus;

public record UploadProcessingResponse(
    Long uploadJobId,
    FileStatus fileStatus,
    int totalRecords,
    int validRecords,
    int rejectedRecords,
    int duplicateRecords,
    String message
) {
}
