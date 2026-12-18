package com.logiflow;

import com.logiflow.dto.UploadJobResponse;
import com.logiflow.dto.UploadProcessingResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.Partner;
import com.logiflow.entity.ProcessingLog;
import com.logiflow.entity.Shipment;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.UserRole;
import com.logiflow.entity.ValidationError;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.ValidationErrorRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.service.ShipmentPersistenceService;
import com.logiflow.service.UploadProcessingCoordinator;
import com.logiflow.service.UploadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@TestPropertySource(properties = {
    "app.jwt.secret=test-only-hs256-jwt-secret-key-at-least-32-bytes-long",
    "app.jwt.expiration-ms=3600000"
})
class Stage4UploadProcessingMySqlIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void registerUploadStorageDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload.storage-dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private PartnerRepository partnerRepository;

    @Autowired
    private UploadJobRepository uploadJobRepository;

    @Autowired
    private ValidationErrorRepository validationErrorRepository;

    @Autowired
    private ProcessingLogRepository processingLogRepository;

    @Autowired
    private UploadService uploadService;

    @Autowired
    private UploadProcessingCoordinator uploadProcessingCoordinator;

    @Autowired
    private ShipmentPersistenceService shipmentPersistenceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void processesMixedCsvAndExistingDbDuplicateWithoutPartialRollbackInRealMySql() {
        Partner partner = createUniquePartner("Stage4 MySQL Partner");
        try {
            authenticateAsPartnerUser(partner.getId());

            String batchOneCsv = "shipment_id,origin,destination,weight,shipment_date,status\n"
                + "SHIP001,DEL,BOM,12.500,2026-12-18,CREATED\n"
                + "SHIP_BAD,DEL,BOM,0,2026-12-18,CREATED\n"
                + "SHIP001,DEL,BOM,12.500,2026-12-18,CREATED\n"
                + "SHIP002,BLR,HYD,8.750,2026-12-18,IN_TRANSIT\n";

            UploadJobResponse uploadedJob1 = uploadService.uploadCsv(new MockMultipartFile(
                "file",
                "stage4-batch-1.csv",
                "text/csv",
                batchOneCsv.getBytes(StandardCharsets.UTF_8)
            ));

            UploadProcessingResponse response1 = uploadProcessingCoordinator.processUpload(uploadedJob1.id());

            assertThat(response1.uploadJobId()).isEqualTo(uploadedJob1.id());
            assertThat(response1.fileStatus()).isEqualTo(FileStatus.COMPLETED_WITH_ERRORS);
            assertThat(response1.totalRecords()).isEqualTo(4);
            assertThat(response1.validRecords()).isEqualTo(2);
            assertThat(response1.rejectedRecords()).isEqualTo(2);
            assertThat(response1.duplicateRecords()).isEqualTo(1);

            UploadJob persistedJob1 = uploadJobRepository.findById(uploadedJob1.id()).orElseThrow();
            assertThat(persistedJob1.getFileStatus()).isEqualTo(FileStatus.COMPLETED_WITH_ERRORS);
            assertThat(persistedJob1.getTotalRecords()).isEqualTo(4);
            assertThat(persistedJob1.getValidRecords()).isEqualTo(2);
            assertThat(persistedJob1.getRejectedRecords()).isEqualTo(2);
            assertThat(persistedJob1.getDuplicateRecords()).isEqualTo(1);
            assertThat(persistedJob1.getCompletedAt()).isNotNull();

            assertThat(countShipmentsForPartner(partner.getId(), "SHIP001")).isEqualTo(1);
            assertThat(countShipmentsForPartner(partner.getId(), "SHIP002")).isEqualTo(1);
            assertThat(countAllShipmentsForPartner(partner.getId())).isEqualTo(2);

            List<ValidationError> job1Errors = validationErrorRepository.findByUploadJobIdOrderByRowNumberAsc(uploadedJob1.id());
            assertThat(job1Errors).hasSize(2);
            assertThat(job1Errors.get(0).getRowNumber()).isEqualTo(3);
            assertThat(job1Errors.get(0).getShipmentId()).isEqualTo("SHIP_BAD");
            assertThat(job1Errors.get(0).getErrorReason()).contains("weight");
            assertThat(job1Errors.get(1).getRowNumber()).isEqualTo(4);
            assertThat(job1Errors.get(1).getShipmentId()).isEqualTo("SHIP001");
            assertThat(job1Errors.get(1).getErrorReason()).containsIgnoringCase("Duplicate");

            List<ProcessingLog> job1Logs = processingLogRepository.findByUploadJobIdOrderByCreatedAtAsc(uploadedJob1.id());
            assertThat(job1Logs).extracting(ProcessingLog::getMessage)
                .anyMatch(msg -> msg.contains("Processing started"))
                .anyMatch(msg -> msg.contains("COMPLETED_WITH_ERRORS"));

            // Second upload for the same partner tests duplicate detection against existing MySQL row SHIP001
            String batchTwoCsv = "shipment_id,origin,destination,weight,shipment_date,status\n"
                + "SHIP001,DEL,BOM,12.500,2026-12-18,CREATED\n"
                + "SHIP003,MAA,CCU,15.000,2026-12-18,DELIVERED\n";

            UploadJobResponse uploadedJob2 = uploadService.uploadCsv(new MockMultipartFile(
                "file",
                "stage4-batch-2.csv",
                "text/csv",
                batchTwoCsv.getBytes(StandardCharsets.UTF_8)
            ));

            UploadProcessingResponse response2 = uploadProcessingCoordinator.processUpload(uploadedJob2.id());

            assertThat(response2.fileStatus()).isEqualTo(FileStatus.COMPLETED_WITH_ERRORS);
            assertThat(response2.totalRecords()).isEqualTo(2);
            assertThat(response2.validRecords()).isEqualTo(1);
            assertThat(response2.rejectedRecords()).isEqualTo(1);
            assertThat(response2.duplicateRecords()).isEqualTo(1);

            assertThat(countShipmentsForPartner(partner.getId(), "SHIP001")).isEqualTo(1);
            assertThat(countShipmentsForPartner(partner.getId(), "SHIP002")).isEqualTo(1);
            assertThat(countShipmentsForPartner(partner.getId(), "SHIP003")).isEqualTo(1);
            assertThat(countAllShipmentsForPartner(partner.getId())).isEqualTo(3);

            List<ValidationError> job2Errors = validationErrorRepository.findByUploadJobIdOrderByRowNumberAsc(uploadedJob2.id());
            assertThat(job2Errors).hasSize(1);
            assertThat(job2Errors.get(0).getRowNumber()).isEqualTo(2);
            assertThat(job2Errors.get(0).getShipmentId()).isEqualTo("SHIP001");
            assertThat(job2Errors.get(0).getErrorReason()).containsIgnoringCase("Duplicate");
        } finally {
            cleanupPartnerData(partner.getId());
        }
    }

    @Test
    void recoversFromRealMySqlUniqueConstraintViolationInsideTransactionAndCommitsSubsequentValidShipment() {
        Partner partner = createUniquePartner("Stage4 Constraint Recovery Partner");
        try {
            UploadJob seedJob = uploadJobRepository.save(new UploadJob(partner, "seed.csv", FileStatus.COMPLETED));
            transactionTemplate.executeWithoutResult(status -> {
                shipmentPersistenceService.insertShipment(new Shipment(
                    partner,
                    seedJob,
                    "SHIP001",
                    "DEL",
                    "BOM",
                    new BigDecimal("10.000"),
                    LocalDate.of(2026, 12, 18),
                    ShipmentStatus.CREATED
                ));
            });

            UploadJob activeJob = uploadJobRepository.save(new UploadJob(partner, "race.csv", FileStatus.QUEUED));

            // Inside one Spring transaction, trigger a real MySQL DataIntegrityViolationException,
            // catch it, record a ValidationError via JPA, insert SHIP002, update UploadJob, and commit.
            transactionTemplate.executeWithoutResult(status -> {
                UploadJob lockedJob = uploadJobRepository.findWithPartnerByIdForUpdate(activeJob.getId()).orElseThrow();
                Partner lockedPartner = lockedJob.getPartner();

                assertThatThrownBy(() -> shipmentPersistenceService.insertShipment(new Shipment(
                    lockedPartner,
                    lockedJob,
                    "SHIP001",
                    "DEL",
                    "BOM",
                    new BigDecimal("10.000"),
                    LocalDate.of(2026, 12, 18),
                    ShipmentStatus.CREATED
                ))).isInstanceOf(DataIntegrityViolationException.class);

                validationErrorRepository.save(new ValidationError(
                    lockedJob,
                    2,
                    "SHIP001",
                    "Duplicate shipment_id conflicts with an existing shipment for this partner."
                ));

                shipmentPersistenceService.insertShipment(new Shipment(
                    lockedPartner,
                    lockedJob,
                    "SHIP002",
                    "BLR",
                    "HYD",
                    new BigDecimal("7.500"),
                    LocalDate.of(2026, 12, 18),
                    ShipmentStatus.IN_TRANSIT
                ));

                lockedJob.setFileStatus(FileStatus.COMPLETED_WITH_ERRORS);
                lockedJob.setTotalRecords(2);
                lockedJob.setValidRecords(1);
                lockedJob.setRejectedRecords(1);
                lockedJob.setDuplicateRecords(1);
                lockedJob.setCompletedAt(Instant.now());
                processingLogRepository.save(new ProcessingLog(lockedJob, LogLevel.INFO, "Recovered from unique constraint conflict."));
            });

            assertThat(countShipmentsForPartner(partner.getId(), "SHIP001")).isEqualTo(1);
            assertThat(countShipmentsForPartner(partner.getId(), "SHIP002")).isEqualTo(1);
            assertThat(countAllShipmentsForPartner(partner.getId())).isEqualTo(2);

            UploadJob committedJob = uploadJobRepository.findById(activeJob.getId()).orElseThrow();
            assertThat(committedJob.getFileStatus()).isEqualTo(FileStatus.COMPLETED_WITH_ERRORS);
            assertThat(committedJob.getValidRecords()).isEqualTo(1);
            assertThat(committedJob.getRejectedRecords()).isEqualTo(1);
            assertThat(committedJob.getDuplicateRecords()).isEqualTo(1);

            List<ValidationError> errors = validationErrorRepository.findByUploadJobIdOrderByRowNumberAsc(activeJob.getId());
            assertThat(errors).hasSize(1);
            assertThat(errors.get(0).getShipmentId()).isEqualTo("SHIP001");
        } finally {
            cleanupPartnerData(partner.getId());
        }
    }

    @Test
    void rollsBackEntireBatchAtomicallyWhenUnexpectedFailureOccursAfterJdbcInsert() {
        Partner partner = createUniquePartner("Stage4 Atomic Rollback Partner");
        try {
            UploadJob job = uploadJobRepository.save(new UploadJob(partner, "rollback.csv", FileStatus.QUEUED));

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                UploadJob lockedJob = uploadJobRepository.findWithPartnerByIdForUpdate(job.getId()).orElseThrow();
                shipmentPersistenceService.insertShipment(new Shipment(
                    lockedJob.getPartner(),
                    lockedJob,
                    "SHIP001",
                    "DEL",
                    "BOM",
                    new BigDecimal("5.000"),
                    LocalDate.of(2026, 12, 18),
                    ShipmentStatus.CREATED
                ));
                validationErrorRepository.save(new ValidationError(lockedJob, 3, "SHIP_BAD", "Weight invalid."));
                throw new IllegalStateException("Simulated unexpected failure mid-processing.");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(countAllShipmentsForPartner(partner.getId())).isZero();
            assertThat(validationErrorRepository.findByUploadJobIdOrderByRowNumberAsc(job.getId())).isEmpty();
        } finally {
            cleanupPartnerData(partner.getId());
        }
    }

    private Partner createUniquePartner(String name) {
        String code = "IT_S4_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        return partnerRepository.save(new Partner(name, code, "ops-" + code.toLowerCase() + "@logiflow.example"));
    }

    private void authenticateAsPartnerUser(Long partnerId) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(
            9001L,
            "stage4-it-" + partnerId + "@logiflow.example",
            null,
            UserRole.PARTNER_USER,
            partnerId,
            true
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    private int countShipmentsForPartner(Long partnerId, String shipmentId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM shipments WHERE partner_id = ? AND shipment_id = ?",
            Integer.class,
            partnerId,
            shipmentId
        );
        return count != null ? count : 0;
    }

    private int countAllShipmentsForPartner(Long partnerId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM shipments WHERE partner_id = ?",
            Integer.class,
            partnerId
        );
        return count != null ? count : 0;
    }

    private void cleanupPartnerData(Long partnerId) {
        jdbcTemplate.update(
            "DELETE pl FROM processing_logs pl INNER JOIN upload_jobs uj ON pl.upload_job_id = uj.id WHERE uj.partner_id = ?",
            partnerId
        );
        jdbcTemplate.update(
            "DELETE ve FROM validation_errors ve INNER JOIN upload_jobs uj ON ve.upload_job_id = uj.id WHERE uj.partner_id = ?",
            partnerId
        );
        jdbcTemplate.update("DELETE FROM shipments WHERE partner_id = ?", partnerId);
        jdbcTemplate.update("DELETE FROM upload_jobs WHERE partner_id = ?", partnerId);
        jdbcTemplate.update("DELETE FROM partners WHERE id = ?", partnerId);
    }
}
