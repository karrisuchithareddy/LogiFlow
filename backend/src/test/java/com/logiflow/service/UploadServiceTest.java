package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.dto.CsvParseSummaryResponse;
import com.logiflow.dto.UploadJobResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.Partner;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.InvalidUploadStateException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UploadServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private PartnerRepository partnerRepository;

    @Mock
    private UploadJobRepository uploadJobRepository;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();
    private final CsvParserService csvParserService = new CsvParserService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private UploadService createService() {
        UploadProperties properties = new UploadProperties();
        properties.setStorageDir(tempDir.toString());
        return new UploadService(
            tenantAuthorizationService,
            partnerRepository,
            uploadJobRepository,
            new CsvFileValidator(properties),
            new LocalFileStorageService(properties),
            csvParserService
        );
    }

    private void authenticateAs(Long userId, UserRole role, Long partnerId) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(
            userId,
            "user" + userId + "@logiflow.example",
            null,
            role,
            partnerId,
            true
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @Test
    void rejectsPlatformAdminInServiceLayer() {
        UploadService service = createService();
        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);
        MockMultipartFile file = new MockMultipartFile("file", "shipments.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.uploadCsv(file))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.parseUpload(10L))
            .isInstanceOf(AccessDeniedException.class);

        verify(uploadJobRepository, never()).save(any());
    }

    @Test
    void createsUploadJobForAuthenticatedPartnerAndStoresUnderServerFilename() {
        UploadService service = createService();
        authenticateAs(10L, UserRole.PARTNER_USER, 5L);

        Partner partner = new Partner("Acme Freight", "ACME_01", "ops@acme.example");
        ReflectionTestUtils.setField(partner, "id", 5L);
        when(partnerRepository.findById(5L)).thenReturn(Optional.of(partner));
        when(uploadJobRepository.save(any(UploadJob.class))).thenAnswer(invocation -> {
            UploadJob job = invocation.getArgument(0);
            ReflectionTestUtils.setField(job, "id", 77L);
            ReflectionTestUtils.setField(job, "createdAt", java.time.Instant.parse("2026-12-18T12:00:00Z"));
            return job;
        });

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "MyPartnerBatch.CSV",
            "text/csv",
            "shipment_id,origin,destination\nSHP-1,DEL,BOM\n".getBytes(StandardCharsets.UTF_8)
        );

        UploadJobResponse response = service.uploadCsv(file);

        assertThat(response.id()).isEqualTo(77L);
        assertThat(response.partnerId()).isEqualTo(5L);
        assertThat(response.originalFilename()).isEqualTo("MyPartnerBatch.CSV");
        assertThat(response.fileStatus()).isEqualTo(FileStatus.QUEUED);

        Path expectedStoredFile = tempDir.toAbsolutePath().normalize().resolve("partner_5").resolve("job_77.csv");
        assertThat(Files.exists(expectedStoredFile)).isTrue();
        assertThat(Files.exists(tempDir.resolve("MyPartnerBatch.CSV"))).isFalse();
    }

    @Test
    void cleansUpStoredFileWhenDatabasePersistenceFails() {
        UploadService service = createService();
        authenticateAs(10L, UserRole.PARTNER_ADMIN, 5L);

        Partner partner = new Partner("Acme Freight", "ACME_01", "ops@acme.example");
        ReflectionTestUtils.setField(partner, "id", 5L);
        when(partnerRepository.findById(5L)).thenReturn(Optional.of(partner));
        when(uploadJobRepository.save(any(UploadJob.class))).thenAnswer(invocation -> {
            UploadJob job = invocation.getArgument(0);
            ReflectionTestUtils.setField(job, "id", 88L);
            return job;
        });
        doThrow(new DataAccessResourceFailureException("Simulated DB flush error"))
            .when(uploadJobRepository).flush();

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "shipments.csv",
            "text/csv",
            "shipment_id,origin,destination\nSHP-1,DEL,BOM\n".getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> service.uploadCsv(file))
            .isInstanceOf(DataAccessResourceFailureException.class);

        Path expectedStoredFile = tempDir.toAbsolutePath().normalize().resolve("partner_5").resolve("job_88.csv");
        assertThat(Files.exists(expectedStoredFile)).isFalse();
    }

    @Test
    void parsesStoredCsvForOwnPartnerAndEnforcesIsolationAndStateGuards() throws Exception {
        UploadService service = createService();
        authenticateAs(10L, UserRole.PARTNER_USER, 5L);

        Partner partner5 = new Partner("Acme Freight", "ACME_01", "ops@acme.example");
        ReflectionTestUtils.setField(partner5, "id", 5L);
        UploadJob job5 = new UploadJob(partner5, "shipments.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job5, "id", 501L);

        Path partnerDir = tempDir.toAbsolutePath().normalize().resolve("partner_5");
        Files.createDirectories(partnerDir);
        Files.writeString(
            partnerDir.resolve("job_501.csv"),
            "shipment_id,origin,destination,weight,shipment_date,status\nSHP-1,DEL,BOM,5.5,2026-12-18,CREATED\n",
            StandardCharsets.UTF_8
        );

        when(uploadJobRepository.findWithPartnerById(501L)).thenReturn(Optional.of(job5));

        CsvParseSummaryResponse summary = service.parseUpload(501L);

        assertThat(summary.uploadJobId()).isEqualTo(501L);
        assertThat(summary.parsingStatus()).isEqualTo("PARSED");
        assertThat(summary.totalParsedRows()).isEqualTo(1);
        assertThat(summary.malformedRows()).isZero();
        assertThat(job5.getTotalRecords()).isEqualTo(1);
        assertThat(job5.getFileStatus()).isEqualTo(FileStatus.QUEUED);

        // Missing stored file
        UploadJob missingFileJob = new UploadJob(partner5, "missing.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(missingFileJob, "id", 502L);
        when(uploadJobRepository.findWithPartnerById(502L)).thenReturn(Optional.of(missingFileJob));

        assertThatThrownBy(() -> service.parseUpload(502L))
            .isInstanceOf(ResourceNotFoundException.class);

        // Non-QUEUED job cannot be re-parsed
        UploadJob completedJob = new UploadJob(partner5, "done.csv", FileStatus.COMPLETED);
        ReflectionTestUtils.setField(completedJob, "id", 503L);
        when(uploadJobRepository.findWithPartnerById(503L)).thenReturn(Optional.of(completedJob));

        assertThatThrownBy(() -> service.parseUpload(503L))
            .isInstanceOf(InvalidUploadStateException.class);

        // Cross-partner access rejected in service layer
        Partner partner9 = new Partner("Other Co", "OTHER_09", "ops@other.example");
        ReflectionTestUtils.setField(partner9, "id", 9L);
        UploadJob otherJob = new UploadJob(partner9, "other.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(otherJob, "id", 901L);
        when(uploadJobRepository.findWithPartnerById(901L)).thenReturn(Optional.of(otherJob));

        assertThatThrownBy(() -> service.parseUpload(901L))
            .isInstanceOf(AccessDeniedException.class);
    }
}
