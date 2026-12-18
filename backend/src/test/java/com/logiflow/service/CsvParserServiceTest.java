package com.logiflow.service;

import com.logiflow.exception.CsvParsingException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvParserServiceTest {

    private final CsvParserService parserService = new CsvParserService();

    private ByteArrayInputStream utf8(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void parsesValidHeadersCaseInsensitivelyWithWhitespaceTrimmingAndBom() {
        String csv = "\uFEFF  Shipment_ID , ORIGIN , destination , Weight , shipment_date , STATUS  \n"
            + "SHP-101,DEL,BOM,12.500,2026-12-18,CREATED\n";
        List<ParsedCsvRow> rows = new ArrayList<>();

        CsvParseResult result = parserService.parse(utf8(csv), rows::add);

        assertThat(result.detectedHeaders()).containsExactly(
            "shipment_id", "origin", "destination", "weight", "shipment_date", "status"
        );
        assertThat(result.totalParsedRows()).isEqualTo(1);
        assertThat(result.malformedRows()).isZero();
        assertThat(result.validationMessages()).isEmpty();

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).rowNumber()).isEqualTo(2L);
        assertThat(rows.get(0).mappedValues().get("shipment_id")).isEqualTo("SHP-101");
        assertThat(rows.get(0).mappedValues().get("status")).isEqualTo("CREATED");
    }

    @Test
    void parsesQuotedFieldsWithCommasAndPreservesOriginalRowNumbers() {
        String csv = "shipment_id,origin,destination,weight,shipment_date,status\n"
            + "SHP-1,\"Delhi, IN\",\"Mumbai, MH\",10.0,2026-12-18,CREATED\n"
            + "SHP-2,BLR,HYD\n"
            + "SHP-3,\"Chennai, TN\",PNQ,4.25,2026-12-18,IN_TRANSIT\n";
        List<ParsedCsvRow> rows = new ArrayList<>();

        CsvParseResult result = parserService.parse(utf8(csv), rows::add);

        assertThat(result.totalParsedRows()).isEqualTo(3);
        assertThat(result.malformedRows()).isEqualTo(1);
        assertThat(result.validationMessages()).hasSize(1);
        assertThat(result.validationMessages().get(0)).contains("Row 3");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).rowNumber()).isEqualTo(2L);
        assertThat(rows.get(0).mappedValues().get("origin")).isEqualTo("Delhi, IN");
        assertThat(rows.get(0).mappedValues().get("destination")).isEqualTo("Mumbai, MH");

        // Row 3 was structurally mismatched (3 columns vs 6), so next valid row keeps original CSV rowNumber 4
        assertThat(rows.get(1).rowNumber()).isEqualTo(4L);
        assertThat(rows.get(1).mappedValues().get("shipment_id")).isEqualTo("SHP-3");
        assertThat(rows.get(1).mappedValues().get("origin")).isEqualTo("Chennai, TN");
    }

    @Test
    void rejectsMissingRequiredHeaders() {
        String csv = "shipment_id,origin,destination,weight\nSHP-1,DEL,BOM,5.0\n";

        assertThatThrownBy(() -> parserService.parse(utf8(csv), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("shipment_date")
            .hasMessageContaining("status");
    }

    @Test
    void rejectsDuplicateNormalizedHeaders() {
        String csv = "shipment_id,origin,destination,weight,shipment_date,status, Origin \n"
            + "SHP-1,DEL,BOM,5.0,2026-12-18,CREATED,DEL\n";

        assertThatThrownBy(() -> parserService.parse(utf8(csv), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("duplicate")
            .hasMessageContaining("origin");
    }

    @Test
    void rejectsEmptyHeaders() {
        String csv = "shipment_id,,destination,weight,shipment_date,status\n"
            + "SHP-1,DEL,BOM,5.0,2026-12-18,CREATED\n";

        assertThatThrownBy(() -> parserService.parse(utf8(csv), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("empty column name");
    }

    @Test
    void rejectsEmptyCsvAndHeaderOnlyCsv() {
        assertThatThrownBy(() -> parserService.parse(utf8(""), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("empty");

        String headerOnly = "shipment_id,origin,destination,weight,shipment_date,status\n";
        assertThatThrownBy(() -> parserService.parse(utf8(headerOnly), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("no data rows");
    }

    @Test
    void rejectsMalformedCsvSyntaxAndInvalidUtf8AndNoUsableRows() {
        // Unclosed quote
        String unclosedQuote = "shipment_id,origin,destination,weight,shipment_date,status\n"
            + "SHP-1,\"DEL,BOM,5.0,2026-12-18,CREATED\n";
        assertThatThrownBy(() -> parserService.parse(utf8(unclosedQuote), row -> {}))
            .isInstanceOf(CsvParsingException.class);

        // Invalid UTF-8 byte sequence (0xFF, 0xFE)
        byte[] invalidUtf8 = new byte[] {
            's', 'h', 'i', 'p', 'm', 'e', 'n', 't', '_', 'i', 'd', ',',
            (byte) 0xFF, (byte) 0xFE, '\n'
        };
        assertThatThrownBy(() -> parserService.parse(new ByteArrayInputStream(invalidUtf8), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("UTF-8");

        // All rows have wrong column count -> no usable data rows
        String allMalformedRows = "shipment_id,origin,destination,weight,shipment_date,status\n"
            + "SHP-1,DEL\n"
            + "SHP-2,BLR,HYD\n";
        assertThatThrownBy(() -> parserService.parse(utf8(allMalformedRows), row -> {}))
            .isInstanceOf(CsvParsingException.class)
            .hasMessageContaining("no usable data rows");
    }
}
