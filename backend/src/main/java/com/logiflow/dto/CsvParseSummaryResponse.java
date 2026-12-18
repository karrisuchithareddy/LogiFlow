package com.logiflow.dto;

import java.util.List;

public record CsvParseSummaryResponse(
    Long uploadJobId,
    String originalFilename,
    String parsingStatus,
    List<String> detectedHeaders,
    int totalParsedRows,
    int malformedRows,
    List<String> validationMessages
) {
}
