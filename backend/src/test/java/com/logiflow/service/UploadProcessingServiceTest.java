package com.logiflow.service;

import com.logiflow.config.UploadProperties;
import com.logiflow.dto.UploadProcessingResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.Partner;
import com.logiflow.entity.ProcessingLog;
import com.logiflow.entity.Shipment;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.UserRole;
import com.logiflow.entity.ValidationError;
import com.logiflow.exception.CsvParsingException;
import com.logiflow.exception.InvalidUploadStateException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UploadProcessingServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private PartnerRepository partnerRepository;

    @Mock
    private UploadJobRepository uploadJobRepository;

    @Mock
    private ShipmentRepository shipmentRepository;

    @Mock
    private ShipmentPersistenceService shipmentPersistenceService;

    @Mock
    private ValidationErrorRepository validationErrorRepository;

    @Mock
    private ProcessingLogRepository processingLogRepository;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();
    private final CsvParserService csvParserService = new CsvParserService();
    private final ShipmentRowValidator shipmentRowValidator = new ShipmentRowValidator();
    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-12-18T12:30:00Z"), ZoneOffset.UTC);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private LocalFileStorageService storageService() {
        UploadProperties properties = new UploadProperties();
        properties.setStorageDir(tempDir.toString());
        return new LocalFileStorageService(properties);
    }

    private UploadProcessingService createProcessingService() {
        return new UploadProcessingService(
            tenantAuthorizationService,
            partnerRepository,
            uploadJobRepository,
            shipmentRepository,
            shipmentPersistenceService,
            validationErrorRepository,
            processingLogRepository,
            storageService(),
            csvParserService,
            shipmentRowValidator,
            fixedClock
        );
    }

    private UploadProcessingCoordinator createCoordinator(UploadProcessingService processingService) {
        UploadProcessingFailureService failureService = new UploadProcessingFailureService(
            uploadJobRepository,
            processingLogRepository,
            fixedClock
        );
        return new UploadProcessingCoordinator(processingService, failureService);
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

    private Path writeCsvForJob(Long partnerId, Long jobId, String content) throws Exception {
        Path partnerDir = tempDir.toAbsolutePath().normalize().resolve("partner_" + partnerId);
        Files.createDirectories(partnerDir);
        Path file = partnerDir.resolve("job_" + jobId + ".csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void processesValidInvalidInCsvDuplicateDbDuplicateAndUniqueConstraintConflictRows() throws Exception {
        authenticateAs(10L, UserRole.PARTNER_USER, 5L);

        Partner partner5 = new Partner("Acme Freight", "ACME_05", "ops@acme.example");
        ReflectionTestUtils.setField(partner5, "id", 5L);
        UploadJob job = new UploadJob(partner5, "batch.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job, "id", 101L);

        String csv = "shipment_id,origin,destination,weight,shipment_date,status\n"
            + "SHP-100,DEL,BOM,12.5,2026-12-18,CREATED\n"
            + " shp-100 ,DEL,BOM,12.5,2026-12-18,CREATED\n"
            + "SHP-DB-DUP,BLR,HYD,8.0,2026-12-18,IN_TRANSIT\n"
            + "SHP-RACE,PNQ,MAA,9.0,2026-12-18,DELIVERED\n"
            + "SHP-BAD, ,BOM,-2,2026-02-30,NOPE\n"
            + "SHP-200,CCU,AMD,4.25,2026-12-18,cancelled\n";
        Path storedFile = writeCsvForJob(5L, 101L, csv);

        when(partnerRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(partner5));
        when(uploadJobRepository.findWithPartnerByIdForUpdate(101L)).thenReturn(Optional.of(job));
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-100")).thenReturn(false);
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-DB-DUP")).thenReturn(true);
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-RACE")).thenReturn(false);
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-200")).thenReturn(false);

        doAnswer(invocation -> {
            Shipment s = invocation.getArgument(0);
            if ("SHP-RACE".equals(s.getShipmentId())) {
                throw new DataIntegrityViolationException("uk_shipments_partner_shipment_id");
            }
            return null;
        }).when(shipmentPersistenceService).insertShipment(any(Shipment.class));

        UploadProcessingResponse response = createProcessingService().processQueuedUpload(101L);

        assertThat(response.uploadJobId()).isEqualTo(101L);
        assertThat(response.fileStatus()).isEqualTo(FileStatus.COMPLETED_WITH_ERRORS);
        assertThat(response.totalRecords()).isEqualTo(6);
        assertThat(response.validRecords()).isEqualTo(2);
        assertThat(response.rejectedRecords()).isEqualTo(4);
        assertThat(response.duplicateRecords()).isEqualTo(3);

        // Consistency: duplicates are not double-counted in rejectedRecords
        assertThat(job.getTotalRecords()).isEqualTo(6);
        assertThat(job.getValidRecords()).isEqualTo(2);
        assertThat(job.getRejectedRecords()).isEqualTo(4);
        assertThat(job.getDuplicateRecords()).isEqualTo(3);
        assertThat(job.getCompletedAt()).isEqualTo(Instant.parse("2026-12-18T12:30:00Z"));
        assertThat(Files.exists(storedFile)).isTrue();

        ArgumentCaptor<ValidationError> errorCaptor = ArgumentCaptor.forClass(ValidationError.class);
        verify(validationErrorRepository, times(4)).save(errorCaptor.capture());
        List<ValidationError> savedErrors = errorCaptor.getAllValues();
        assertThat(savedErrors).extracting(ValidationError::getRowNumber).containsExactly(3, 4, 5, 6);
        assertThat(savedErrors.get(3).getErrorReason()).contains("origin").contains("weight").contains("shipment_date").contains("status");

        ArgumentCaptor<ProcessingLog> logCaptor = ArgumentCaptor.forClass(ProcessingLog.class);
        verify(processingLogRepository, atLeastOnce()).save(logCaptor.capture());
        assertThat(logCaptor.getAllValues()).extracting(ProcessingLog::getMessage)
            .anyMatch(msg -> msg.contains("Processing started"))
            .anyMatch(msg -> msg.contains("Validation summary"))
            .anyMatch(msg -> msg.contains("COMPLETED_WITH_ERRORS"));
    }

    @Test
    void allowsSameShipmentIdForDifferentPartnerAndMarksCleanUploadCompleted() throws Exception {
        authenticateAs(20L, UserRole.PARTNER_ADMIN, 9L);

        Partner partner9 = new Partner("Beta Logistics", "BETA_09", "ops@beta.example");
        ReflectionTestUtils.setField(partner9, "id", 9L);
        UploadJob job = new UploadJob(partner9, "beta.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job, "id", 201L);

        writeCsvForJob(
            9L,
            201L,
            "shipment_id,origin,destination,weight,shipment_date,status\nSHP-100,DEL,BOM,5.0,2026-12-18,CREATED\n"
        );

        when(partnerRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(partner9));
        when(uploadJobRepository.findWithPartnerByIdForUpdate(201L)).thenReturn(Optional.of(job));
        when(shipmentRepository.existsByPartnerIdAndShipmentId(9L, "SHP-100")).thenReturn(false);

        UploadProcessingResponse response = createProcessingService().processQueuedUpload(201L);

        assertThat(response.fileStatus()).isEqualTo(FileStatus.COMPLETED);
        assertThat(response.validRecords()).isEqualTo(1);
        assertThat(response.rejectedRecords()).isZero();
        assertThat(response.duplicateRecords()).isZero();
        verify(validationErrorRepository, never()).save(any());
        verify(shipmentRepository, never()).existsByPartnerIdAndShipmentId(5L, "SHP-100");
    }

    @Test
    void rejectsPlatformAdminCrossPartnerAccessAndRepeatedProcessing() {
        UploadProcessingService service = createProcessingService();

        // PLATFORM_ADMIN rejected
        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);
        assertThatThrownBy(() -> service.processQueuedUpload(101L))
            .isInstanceOf(AccessDeniedException.class);

        // Cross-partner rejected
        authenticateAs(10L, UserRole.PARTNER_USER, 5L);
        Partner partner5 = new Partner("Acme", "ACME_05", "ops@acme.example");
        ReflectionTestUtils.setField(partner5, "id", 5L);
        Partner partner9 = new Partner("Beta", "BETA_09", "ops@beta.example");
        ReflectionTestUtils.setField(partner9, "id", 9L);
        UploadJob partner9Job = new UploadJob(partner9, "beta.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(partner9Job, "id", 901L);

        when(partnerRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(partner5));
        when(uploadJobRepository.findWithPartnerByIdForUpdate(901L)).thenReturn(Optional.of(partner9Job));

        assertThatThrownBy(() -> service.processQueuedUpload(901L))
            .isInstanceOf(AccessDeniedException.class);

        // Repeated processing rejected
        UploadJob alreadyCompleted = new UploadJob(partner5, "done.csv", FileStatus.COMPLETED);
        ReflectionTestUtils.setField(alreadyCompleted, "id", 102L);
        when(uploadJobRepository.findWithPartnerByIdForUpdate(102L)).thenReturn(Optional.of(alreadyCompleted));

        assertThatThrownBy(() -> service.processQueuedUpload(102L))
            .isInstanceOf(InvalidUploadStateException.class);

        verify(shipmentPersistenceService, never()).insertShipment(any());
    }

    @Test
    void recordsFailureAndNeverMarksCompletedWhenProcessingFails() throws Exception {
        authenticateAs(10L, UserRole.PARTNER_USER, 5L);

        Partner partner5 = new Partner("Acme", "ACME_05", "ops@acme.example");
        ReflectionTestUtils.setField(partner5, "id", 5L);
        UploadJob job = new UploadJob(partner5, "broken.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job, "id", 301L);

        Path storedFile = writeCsvForJob(5L, 301L, "shipment_id,origin\nSHP-1,DEL\n");

        when(partnerRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(partner5));
        when(uploadJobRepository.findWithPartnerByIdForUpdate(301L)).thenReturn(Optional.of(job));

        UploadProcessingCoordinator coordinator = createCoordinator(createProcessingService());

        assertThatThrownBy(() -> coordinator.processUpload(301L))
            .isInstanceOf(CsvParsingException.class);

        assertThat(job.getFileStatus()).isEqualTo(FileStatus.FAILED);
        assertThat(Files.exists(storedFile)).isTrue();
        verify(shipmentPersistenceService, never()).insertShipment(any());

        ArgumentCaptor<ProcessingLog> logCaptor = ArgumentCaptor.forClass(ProcessingLog.class);
        verify(processingLogRepository, atLeastOnce()).save(logCaptor.capture());
        assertThat(logCaptor.getAllValues())
            .anyMatch(l -> l.getLogLevel() == LogLevel.ERROR && l.getMessage().contains("invalid CSV structure"));
    }

    @Test
    void preventsConcurrentDoubleProcessingViaLockingAndStateGuard() throws Exception {
        Partner partner5 = new Partner("Acme", "ACME_05", "ops@acme.example");
        ReflectionTestUtils.setField(partner5, "id", 5L);
        UploadJob job = new UploadJob(partner5, "concurrent.csv", FileStatus.QUEUED);
        ReflectionTestUtils.setField(job, "id", 401L);

        writeCsvForJob(
            5L,
            401L,
            "shipment_id,origin,destination,weight,shipment_date,status\nSHP-C1,DEL,BOM,5.0,2026-12-18,CREATED\n"
        );

        ReentrantLock dbRowLock = new ReentrantLock();
        when(partnerRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(partner5));
        when(uploadJobRepository.findWithPartnerByIdForUpdate(401L)).thenAnswer(inv -> {
            dbRowLock.lock();
            return Optional.of(job);
        });
        when(shipmentRepository.existsByPartnerIdAndShipmentId(5L, "SHP-C1")).thenReturn(false);

        UploadProcessingService service = createProcessingService();
        CountDownLatch bothThreadsStarted = new CountDownLatch(2);

        Callable<Object> task = () -> {
            authenticateAs(10L, UserRole.PARTNER_USER, 5L);
            bothThreadsStarted.countDown();
            bothThreadsStarted.await();
            try {
                return service.processQueuedUpload(401L);
            } catch (Exception ex) {
                return ex;
            } finally {
                SecurityContextHolder.clearContext();
                if (dbRowLock.isHeldByCurrentThread()) {
                    dbRowLock.unlock();
                }
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> f1 = pool.submit(task);
            Future<Object> f2 = pool.submit(task);

            Object r1 = f1.get();
            Object r2 = f2.get();

            List<Object> results = List.of(r1, r2);
            assertThat(results.stream().filter(UploadProcessingResponse.class::isInstance).count()).isEqualTo(1);
            assertThat(results.stream().filter(InvalidUploadStateException.class::isInstance).count()).isEqualTo(1);
            verify(shipmentPersistenceService, times(1)).insertShipment(any(Shipment.class));
        } finally {
            pool.shutdownNow();
        }
    }
}
