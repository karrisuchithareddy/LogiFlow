package com.logiflow.dto;

import java.time.Instant;

public record UploadRejectionResponse(
    Long id,
    Long uploadJobId,
    Integer rowNumber,
    String shipmentId,
    String errorReason,
    Instant createdAt
) {
}
