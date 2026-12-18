package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.exception.FileTooLargeException;
import com.logiflow.exception.InvalidFileUploadException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CsvFileValidatorTest {

    private CsvFileValidator createValidator() {
        return new CsvFileValidator(new UploadProperties());
    }

    @Test
    void acceptsValidCsvAndUppercaseExtension() {
        CsvFileValidator validator = createValidator();
        MockMultipartFile file = new MockMultipartFile(
            "file",
            "SHIPMENTS_2026.CSV",
            "text/csv",
            "shipment_id,origin,destination,weight,shipment_date,status\nSHP-1,DEL,BOM,5.2,2026-12-18,CREATED\n"
                .getBytes(StandardCharsets.UTF_8)
        );

        String safeName = validator.validate(file);

        assertThat(safeName).isEqualTo("SHIPMENTS_2026.CSV");
    }

    @Test
    void rejectsEmptyOrMissingFile() {
        CsvFileValidator validator = createValidator();

        assertThatThrownBy(() -> validator.validate(null))
            .isInstanceOf(InvalidFileUploadException.class);

        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
        assertThatThrownBy(() -> validator.validate(emptyFile))
            .isInstanceOf(InvalidFileUploadException.class);
    }

    @Test
    void rejectsNonCsvExtensionAndUnsafePathFilenames() {
        CsvFileValidator validator = createValidator();
        byte[] text = "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8);

        MockMultipartFile txtFile = new MockMultipartFile("file", "shipments.txt", "text/plain", text);
        assertThatThrownBy(() -> validator.validate(txtFile))
            .isInstanceOf(InvalidFileUploadException.class)
            .hasMessageContaining(".csv");

        MockMultipartFile traversalFile = new MockMultipartFile("file", "../shipments.csv", "text/csv", text);
        assertThatThrownBy(() -> validator.validate(traversalFile))
            .isInstanceOf(InvalidFileUploadException.class)
            .hasMessageContaining("unsafe path");

        MockMultipartFile slashFile = new MockMultipartFile("file", "dir/shipments.csv", "text/csv", text);
        assertThatThrownBy(() -> validator.validate(slashFile))
            .isInstanceOf(InvalidFileUploadException.class)
            .hasMessageContaining("unsafe path");
    }

    @Test
    void rejectsBinaryContentMasqueradingAsCsv() {
        CsvFileValidator validator = createValidator();
        byte[] pdfBytes = "%PDF-1.7\n...".getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile fakeCsv = new MockMultipartFile("file", "report.csv", "text/csv", pdfBytes);

        assertThatThrownBy(() -> validator.validate(fakeCsv))
            .isInstanceOf(InvalidFileUploadException.class);
    }

    @Test
    void rejectsFileExceedingTenMegabyteDefaultLimit() {
        CsvFileValidator validator = createValidator();
        MultipartFile oversized = mock(MultipartFile.class);
        when(oversized.isEmpty()).thenReturn(false);
        when(oversized.getSize()).thenReturn(10L * 1024L * 1024L + 1L);

        assertThatThrownBy(() -> validator.validate(oversized))
            .isInstanceOf(FileTooLargeException.class);
    }
}
