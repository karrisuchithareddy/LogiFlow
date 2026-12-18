package com.logiflow.service;

import java.util.List;
import java.util.Map;

/**
 * Internal representation of a single structurally valid CSV data row.
 * Not exposed directly by public API DTOs.
 */
public record ParsedCsvRow(
    long rowNumber,
    List<String> values,
    Map<String, String> mappedValues
) {
}
