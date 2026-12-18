package com.logiflow.service;

public record MalformedCsvRow(
    long rowNumber,
    String shipmentId,
    String reason
) {
}
