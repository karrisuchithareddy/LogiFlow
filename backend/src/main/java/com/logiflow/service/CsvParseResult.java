package com.logiflow.service;

import java.util.List;

public record CsvParseResult(
    List<String> detectedHeaders,
    int totalParsedRows,
    int malformedRows,
    List<String> validationMessages
) {
}
