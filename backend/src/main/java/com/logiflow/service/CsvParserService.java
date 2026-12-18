package com.logiflow.service;

import com.logiflow.exception.CsvParsingException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@Service
public class CsvParserService {

    public static final List<String> REQUIRED_HEADERS = List.of(
        "shipment_id",
        "origin",
        "destination",
        "weight",
        "shipment_date",
        "status"
    );

    private static final int MAX_VALIDATION_MESSAGES = 50;

    public CsvParseResult parse(InputStream inputStream, Consumer<ParsedCsvRow> rowConsumer) {
        return parse(inputStream, rowConsumer, malformed -> {});
    }

    public CsvParseResult parse(
        InputStream inputStream,
        Consumer<ParsedCsvRow> rowConsumer,
        Consumer<MalformedCsvRow> malformedRowConsumer
    ) {
        if (inputStream == null) {
            throw new CsvParsingException("CSV input stream must not be null.");
        }
        Consumer<ParsedCsvRow> consumer = rowConsumer != null ? rowConsumer : row -> {};
        Consumer<MalformedCsvRow> malformedConsumer = malformedRowConsumer != null ? malformedRowConsumer : row -> {};

        CharsetDecoder utf8Decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);

        try (PushbackReader reader = new PushbackReader(
            new BufferedReader(new InputStreamReader(inputStream, utf8Decoder)), 1
        )) {
            stripUtf8BomIfPresent(reader);

            try (CSVParser parser = CSVParser.parse(reader, CSVFormat.DEFAULT)) {
                Iterator<CSVRecord> iterator = parser.iterator();

                if (!hasNextRecord(iterator, 1)) {
                    throw new CsvParsingException("CSV file is empty.");
                }

                CSVRecord headerRecord = nextRecord(iterator, 1);
                List<String> headers = validateAndNormalizeHeaders(headerRecord);

                int totalDataRows = 0;
                int malformedRows = 0;
                List<String> validationMessages = new ArrayList<>();

                while (hasNextRecord(iterator, totalDataRows + 2L)) {
                    CSVRecord record = nextRecord(iterator, totalDataRows + 2L);
                    long rowNumber = record.getRecordNumber();
                    totalDataRows++;

                    if (record.size() != headers.size()) {
                        malformedRows++;
                        String reason = "Row " + rowNumber + ": expected " + headers.size()
                            + " columns but found " + record.size() + ".";
                        if (validationMessages.size() < MAX_VALIDATION_MESSAGES) {
                            validationMessages.add(reason);
                        }
                        String rawShipmentId = extractRawShipmentId(headers, record);
                        malformedConsumer.accept(new MalformedCsvRow(rowNumber, rawShipmentId, reason));
                        continue;
                    }

                    List<String> values = new ArrayList<>(headers.size());
                    Map<String, String> mappedValues = new LinkedHashMap<>(headers.size());
                    for (int i = 0; i < headers.size(); i++) {
                        String value = record.get(i);
                        values.add(value);
                        mappedValues.put(headers.get(i), value);
                    }
                    consumer.accept(new ParsedCsvRow(
                        rowNumber,
                        List.copyOf(values),
                        Collections.unmodifiableMap(mappedValues)
                    ));
                }

                if (totalDataRows == 0) {
                    throw new CsvParsingException("CSV file contains headers only and no data rows.");
                }
                if (totalDataRows - malformedRows <= 0) {
                    throw new CsvParsingException("CSV file contains no usable data rows.");
                }

                return new CsvParseResult(
                    List.copyOf(headers),
                    totalDataRows,
                    malformedRows,
                    List.copyOf(validationMessages)
                );
            }
        } catch (CsvParsingException ex) {
            throw ex;
        } catch (CharacterCodingException ex) {
            throw new CsvParsingException("CSV file contains invalid UTF-8 characters.", ex);
        } catch (IOException | UncheckedIOException | IllegalStateException ex) {
            if (hasCharacterCodingCause(ex)) {
                throw new CsvParsingException("CSV file contains invalid UTF-8 characters.", ex);
            }
            throw new CsvParsingException("Malformed CSV file structure.", ex);
        }
    }

    private void stripUtf8BomIfPresent(PushbackReader reader) throws IOException {
        int firstChar = reader.read();
        if (firstChar == -1) {
            throw new CsvParsingException("CSV file is empty.");
        }
        if (firstChar != '\uFEFF') {
            reader.unread(firstChar);
        }
    }

    private boolean hasNextRecord(Iterator<CSVRecord> iterator, long expectedRowNumber) {
        try {
            return iterator.hasNext();
        } catch (UncheckedIOException | IllegalStateException ex) {
            throw translateCsvIteratorException(ex, expectedRowNumber);
        }
    }

    private CSVRecord nextRecord(Iterator<CSVRecord> iterator, long expectedRowNumber) {
        try {
            return iterator.next();
        } catch (UncheckedIOException | IllegalStateException ex) {
            throw translateCsvIteratorException(ex, expectedRowNumber);
        }
    }

    private CsvParsingException translateCsvIteratorException(RuntimeException ex, long rowNumber) {
        if (hasCharacterCodingCause(ex)) {
            return new CsvParsingException("CSV file contains invalid UTF-8 characters.", ex);
        }
        return new CsvParsingException("Malformed CSV record near row " + rowNumber + ".", ex);
    }

    private boolean hasCharacterCodingCause(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CharacterCodingException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private List<String> validateAndNormalizeHeaders(CSVRecord headerRecord) {
        if (headerRecord == null || headerRecord.size() == 0) {
            throw new CsvParsingException("CSV header row is missing or empty.");
        }

        List<String> normalizedHeaders = new ArrayList<>(headerRecord.size());
        Set<String> seenHeaders = new LinkedHashSet<>();

        for (int i = 0; i < headerRecord.size(); i++) {
            String rawHeader = headerRecord.get(i);
            String normalized = rawHeader == null
                ? ""
                : rawHeader.replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT);

            if (normalized.isEmpty()) {
                throw new CsvParsingException("CSV header contains an empty column name at position " + (i + 1) + ".");
            }
            if (!seenHeaders.add(normalized)) {
                throw new CsvParsingException("CSV header contains duplicate column: " + normalized);
            }
            normalizedHeaders.add(normalized);
        }

        List<String> missingHeaders = new ArrayList<>();
        for (String required : REQUIRED_HEADERS) {
            if (!seenHeaders.contains(required)) {
                missingHeaders.add(required);
            }
        }
        if (!missingHeaders.isEmpty()) {
            throw new CsvParsingException(
                "CSV is missing required headers: " + String.join(", ", missingHeaders)
            );
        }

        return normalizedHeaders;
    }

    private String extractRawShipmentId(List<String> headers, CSVRecord record) {
        int index = headers.indexOf("shipment_id");
        if (index >= 0 && index < record.size()) {
            String value = record.get(index);
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed;
                }
            }
        }
        return null;
    }
}
