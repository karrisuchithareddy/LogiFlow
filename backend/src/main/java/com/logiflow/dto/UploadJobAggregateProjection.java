package com.logiflow.dto;

public record UploadJobAggregateProjection(
    long totalUploadJobs,
    long completedUploadJobs,
    long completedWithErrorsUploadJobs,
    long failedUploadJobs,
    long totalRejectedRecords
) {
}
