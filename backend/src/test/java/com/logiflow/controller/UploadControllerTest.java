package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.dto.ProcessingLogEntryResponse;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.dto.UploadRejectionResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.Partner;
import com.logiflow.entity.Shipment;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.security.TenantAuthorizationService;
import com.logiflow.service.CsvFileValidator;
import com.logiflow.service.CsvParserService;
import com.logiflow.service.LocalFileStorageService;
import com.logiflow.service.ShipmentPersistenceService;
import com.logiflow.service.ShipmentRowValidator;
import com.logiflow.service.UploadProcessingCoordinator;
import com.logiflow.service.UploadProcessingFailureService;
import com.logiflow.service.UploadProcessingService;
import com.logiflow.service.UploadQueryService;
import com.logiflow.service.UploadService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UploadController.class)
@Import({
    UploadService.class,
    UploadProcessingCoordinator.class,
    UploadProcessingService.class,
    UploadProcessingFailureService.class,
    UploadQueryService.class,
    ShipmentRowValidator.class,
    CsvFileValidator.class,
    CsvParserService.class,
    LocalFileStorageService.class,
    TenantAuthorizationService.class,
    TimeConfig.class,
    PasswordConfig.class,
    JwtService.class,
    CustomUserDetailsService.class,
    JwtAuthenticationFilter.class,
    RestAuthenticationEntryPoint.class,
    RestAccessDeniedHandler.class,
    SecurityConfig.class,
    GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
    "app.jwt.secret=test-only-hs256-jwt-secret-key-at-least-32-bytes-long",
    "app.jwt.expiration-ms=3600000",
    "app.upload.max-file-size-bytes=128"
})
class UploadControllerTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void uploadProps(DynamicPropertyRegistry registry) {
        registry.add("app.upload.storage-dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private PartnerRepository partnerRepository;

    @MockitoBean
    private UploadJobRepository uploadJobRepository;

    @MockitoBean
    private ShipmentRepository shipmentRepository;

    @MockitoBean
    private ShipmentPersistenceService shipmentPersistenceService;

    @MockitoBean
    private ValidationErrorRepository validationErrorRepository;

    @MockitoBean
    private ProcessingLogRepository processingLogRepository;

    @MockitoBean
    private UserRepository userRepository;

    private String tokenFor(Long userId, String email, UserRole role, Long partnerId) {
        when(userRepository.existsByIdAndActiveTrue(userId)).thenReturn(true);
        return jwtService.generateToken(userId, email, role, partnerId);
    }

    private Partner stubPartnerAndJobSave(Long partnerId, Long jobId) {
        Partner partner = new Partner("Partner " + partnerId, "PRT_" + partnerId, "ops@partner.example");
        ReflectionTestUtils.setField(partner, "id", partnerId);
        when(partnerRepository.findById(partnerId)).thenReturn(Optional.of(partner));
        when(partnerRepository.findByIdForUpdate(partnerId)).thenReturn(Optional.of(partner));
        when(uploadJobRepository.save(any(UploadJob.class))).thenAnswer(invocation -> {
            UploadJob job = invocation.getArgument(0);
            if (job.getId() == null) {
                ReflectionTestUtils.setField(job, "id", jobId);
            }
            if (job.getCreatedAt() == null) {
                ReflectionTestUtils.setField(job, "createdAt", Instant.parse("2026-12-18T12:00:00Z"));
            }
            return job;
        });
        return partner;
    }

    @Test
    void partnerUserUploadsCsvSuccessfullyAndIgnoresClientSuppliedPartnerId() throws Exception {
        String token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        stubPartnerAndJobSave(5L, 101L);

        MockMultipartFile csvFile = new MockMultipartFile(
            "file",
            "daily_shipments.csv",
            "text/csv",
            "shipment_id,origin,destination\nSHP-1,DEL,BOM\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(
                multipart("/api/uploads")
                    .file(csvFile)
                    .param("partnerId", "99")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(101))
            .andExpect(jsonPath("$.partnerId").value(5))
            .andExpect(jsonPath("$.originalFilename").value("daily_shipments.csv"))
            .andExpect(jsonPath("$.fileStatus").value("QUEUED"))
            .andExpect(jsonPath("$.createdAt").isNotEmpty())
            .andExpect(content().string(not(containsString("storage"))))
            .andExpect(content().string(not(containsString("job_101.csv"))));

        verify(partnerRepository, never()).findById(99L);
        Path expectedStoredFile = tempUploadDir.toAbsolutePath().normalize().resolve("partner_5").resolve("job_101.csv");
        assertThat(Files.exists(expectedStoredFile)).isTrue();
    }

    @Test
    void partnerAdminUploadsUppercaseCsvSuccessfully() throws Exception {
        String token = tokenFor(21L, "admin@acme.example", UserRole.PARTNER_ADMIN, 6L);
        stubPartnerAndJobSave(6L, 102L);

        MockMultipartFile csvFile = new MockMultipartFile(
            "file",
            "UPPERCASE_BATCH.CSV",
            "application/octet-stream",
            "shipment_id,origin,destination\nSHP-2,BLR,HYD\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(
                multipart("/api/uploads")
                    .file(csvFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(102))
            .andExpect(jsonPath("$.partnerId").value(6))
            .andExpect(jsonPath("$.originalFilename").value("UPPERCASE_BATCH.CSV"));
    }

    @Test
    void rejectsMissingEmptyNonCsvAndOversizedFiles() throws Exception {
        String token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        stubPartnerAndJobSave(5L, 999L);

        mockMvc.perform(
                multipart("/api/uploads")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
        mockMvc.perform(
                multipart("/api/uploads")
                    .file(emptyFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        MockMultipartFile txtFile = new MockMultipartFile(
            "file",
            "shipments.txt",
            "text/plain",
            "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(
                multipart("/api/uploads")
                    .file(txtFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        byte[] largeBytes = ("a,b\n" + "1234567890,".repeat(20)).getBytes(StandardCharsets.UTF_8);
        MockMultipartFile largeFile = new MockMultipartFile("file", "large.csv", "text/csv", largeBytes);
        mockMvc.perform(
                multipart("/api/uploads")
                    .file(largeFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.status").value(413));

        verify(uploadJobRepository, never()).save(any());
    }

    @Test
    void rejectsUnauthenticatedAndPlatformAdminUploads() throws Exception {
        MockMultipartFile csvFile = new MockMultipartFile(
            "file",
            "shipments.csv",
            "text/csv",
            "shipment_id,origin\nSHP-1,DEL\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/uploads").file(csvFile))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);
        mockMvc.perform(
                multipart("/api/uploads")
                    .file(csvFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        verify(uploadJobRepository, never()).save(any());
    }

    @Test
    void parsesPartnerUploadAndEnforcesAuthAndIsolationAndErrorHandling() throws Exception {
        String partner5Token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        Partner partner5 = stubPartnerAndJobSave(5L, 201L);
        UploadJob job201 = new UploadJob(partner5, "valid_batch.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job201, "id", 201L);

        Path partner5Dir = tempUploadDir.toAbsolutePath().normalize().resolve("partner_5");
        Files.createDirectories(partner5Dir);
        Files.writeString(
            partner5Dir.resolve("job_201.csv"),
            "\uFEFF Shipment_ID , origin , destination , weight , shipment_date , status \n"
                + "SHP-1,\"Delhi, IN\",BOM,5.2,2026-12-18,CREATED\n"
                + "SHP-2,BLR\n",
            StandardCharsets.UTF_8
        );
        when(uploadJobRepository.findWithPartnerById(201L)).thenReturn(Optional.of(job201));

        mockMvc.perform(
                post("/api/uploads/201/parse")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.uploadJobId").value(201))
            .andExpect(jsonPath("$.originalFilename").value("valid_batch.csv"))
            .andExpect(jsonPath("$.parsingStatus").value("PARSED_WITH_MALFORMED_ROWS"))
            .andExpect(jsonPath("$.detectedHeaders", hasSize(6)))
            .andExpect(jsonPath("$.totalParsedRows").value(2))
            .andExpect(jsonPath("$.malformedRows").value(1))
            .andExpect(jsonPath("$.validationMessages[0]", containsString("Row 3")))
            .andExpect(content().string(not(containsString("job_201.csv"))));

        mockMvc.perform(post("/api/uploads/201/parse"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(
                post("/api/uploads/201/parse")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        Partner partner9 = new Partner("Other Partner", "OTHER_09", "ops@other.example");
        ReflectionTestUtils.setField(partner9, "id", 9L);
        UploadJob job901 = new UploadJob(partner9, "other.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job901, "id", 901L);
        when(uploadJobRepository.findWithPartnerById(901L)).thenReturn(Optional.of(job901));

        mockMvc.perform(
                post("/api/uploads/901/parse")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        UploadJob missingStoredJob = new UploadJob(partner5, "ghost.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(missingStoredJob, "id", 202L);
        when(uploadJobRepository.findWithPartnerById(202L)).thenReturn(Optional.of(missingStoredJob));

        mockMvc.perform(
                post("/api/uploads/202/parse")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(content().string(not(containsString("partner_5"))));
    }

    @Test
    void processesPartnerUploadAndEnforcesAuthIsolationAndRepeatedGuard() throws Exception {
        String partner5Token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        Partner partner5 = stubPartnerAndJobSave(5L, 301L);
        UploadJob job301 = new UploadJob(partner5, "process_batch.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job301, "id", 301L);

        Path partner5Dir = tempUploadDir.toAbsolutePath().normalize().resolve("partner_5");
        Files.createDirectories(partner5Dir);
        Files.writeString(
            partner5Dir.resolve("job_301.csv"),
            "shipment_id,origin,destination,weight,shipment_date,status\n"
                + "SHP-10,DEL,BOM,5.25,2026-12-18,CREATED\n"
                + "SHP-10,DEL,BOM,5.25,2026-12-18,CREATED\n"
                + "SHP-11,,BOM,-1,2026-12-18,BAD\n",
            StandardCharsets.UTF_8
        );

        when(uploadJobRepository.findWithPartnerByIdForUpdate(301L)).thenReturn(Optional.of(job301));
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-10")).thenReturn(false);

        // Successful processing with 1 valid, 1 duplicate, 1 validation error -> COMPLETED_WITH_ERRORS
        mockMvc.perform(
                post("/api/uploads/301/process")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.uploadJobId").value(301))
            .andExpect(jsonPath("$.fileStatus").value("COMPLETED_WITH_ERRORS"))
            .andExpect(jsonPath("$.totalRecords").value(3))
            .andExpect(jsonPath("$.validRecords").value(1))
            .andExpect(jsonPath("$.rejectedRecords").value(2))
            .andExpect(jsonPath("$.duplicateRecords").value(1))
            .andExpect(content().string(not(containsString("job_301.csv"))));

        // Repeated processing -> 409 Conflict
        mockMvc.perform(
                post("/api/uploads/301/process")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        // Unauthenticated -> 401
        mockMvc.perform(post("/api/uploads/301/process"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        // PLATFORM_ADMIN -> 403
        mockMvc.perform(
                post("/api/uploads/301/process")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        // Cross-partner -> 403
        Partner partner9 = new Partner("Other Co", "OTHER_09", "ops@other.example");
        ReflectionTestUtils.setField(partner9, "id", 9L);
        UploadJob job902 = new UploadJob(partner9, "other.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job902, "id", 902L);
        when(uploadJobRepository.findWithPartnerByIdForUpdate(902L)).thenReturn(Optional.of(job902));

        mockMvc.perform(
                post("/api/uploads/902/process")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void listsUploadHistoryDetailsAndRejectionsWithPartnerIsolation() throws Exception {
        String partner5Token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        UploadJobSummaryResponse jobSummary = new UploadJobSummaryResponse(
            101L,
            5L,
            "daily.csv",
            FileStatus.COMPLETED_WITH_ERRORS,
            4,
            2,
            2,
            1,
            Instant.parse("2026-12-18T10:00:00Z"),
            Instant.parse("2026-12-18T10:01:00Z")
        );
        when(uploadJobRepository.findSummariesByPartnerId(5L, Pageable.unpaged())).thenReturn(List.of(jobSummary));
        when(uploadJobRepository.findSummaryByIdAndPartnerId(101L, 5L)).thenReturn(Optional.of(jobSummary));
        when(uploadJobRepository.findSummaryByIdAndPartnerId(902L, 5L)).thenReturn(Optional.empty());
        when(processingLogRepository.findEntriesByUploadJobId(101L)).thenReturn(List.of(
            new ProcessingLogEntryResponse(1L, LogLevel.INFO, "Processing started.", Instant.parse("2026-12-18T10:00:10Z"))
        ));
        when(validationErrorRepository.findRejectionsByUploadJobId(101L)).thenReturn(List.of(
            new UploadRejectionResponse(11L, 101L, 3, "SHIP_BAD", "weight must be greater than 0.", Instant.parse("2026-12-18T10:00:20Z"))
        ));

        mockMvc.perform(
                get("/api/uploads")
                    .param("partnerId", "999")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].id").value(101))
            .andExpect(jsonPath("$[0].originalFilename").value("daily.csv"))
            .andExpect(jsonPath("$[0].fileStatus").value("COMPLETED_WITH_ERRORS"))
            .andExpect(jsonPath("$[0].completedAt").value("2026-12-18T10:01:00Z"));

        mockMvc.perform(
                get("/api/uploads/101")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(101))
            .andExpect(jsonPath("$.summaryMessage").value(containsString("4 records")))
            .andExpect(jsonPath("$.processingLogs", hasSize(1)))
            .andExpect(content().string(not(containsString("partner_5"))));

        mockMvc.perform(
                get("/api/uploads/101/rejections")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].rowNumber").value(3))
            .andExpect(jsonPath("$[0].shipmentId").value("SHIP_BAD"))
            .andExpect(jsonPath("$[0].errorReason").value("weight must be greater than 0."));

        // Cross-partner or non-existent upload job returns 404 to prevent existence disclosure
        mockMvc.perform(
                get("/api/uploads/902")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("Upload job not found."));

        mockMvc.perform(
                get("/api/uploads/902/rejections")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("Upload job not found."));

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/uploads")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/uploads/101")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/uploads/101/rejections")).andExpect(status().isUnauthorized());

        // PLATFORM_ADMIN -> 403
        mockMvc.perform(get("/api/uploads").header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/uploads/101").header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/uploads/101/rejections").header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken))
            .andExpect(status().isForbidden());
    }
}
