package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.exception.FileStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService createStorageService() {
        UploadProperties properties = new UploadProperties();
        properties.setStorageDir(tempDir.toString());
        return new LocalFileStorageService(properties);
    }

    @Test
    void storesCsvUnderServerGeneratedPathWithoutUsingClientFilename() throws Exception {
        LocalFileStorageService storageService = createStorageService();
        byte[] csvBytes = "shipment_id,origin,destination\nSHP-1,DEL,BOM\n".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "client-supplied-name.CSV", "text/csv", csvBytes);

        Path storedPath = storageService.storeCsv(5L, 42L, file);

        assertThat(storedPath).isEqualTo(tempDir.toAbsolutePath().normalize().resolve("partner_5").resolve("job_42.csv"));
        assertThat(storedPath.getFileName().toString()).isEqualTo("job_42.csv");
        assertThat(Files.exists(storedPath)).isTrue();
        assertThat(Files.readAllBytes(storedPath)).isEqualTo(csvBytes);
    }

    @Test
    void doesNotOverwriteExistingStoredFile() {
        LocalFileStorageService storageService = createStorageService();
        MockMultipartFile first = new MockMultipartFile("file", "a.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile second = new MockMultipartFile("file", "b.csv", "text/csv", "a,b\n3,4\n".getBytes(StandardCharsets.UTF_8));

        storageService.storeCsv(5L, 99L, first);

        assertThatThrownBy(() -> storageService.storeCsv(5L, 99L, second))
            .isInstanceOf(FileStorageException.class);
    }
}
