package com.logiflow;

import com.logiflow.entity.FileStatus;
import com.logiflow.entity.LogLevel;
import com.logiflow.entity.Partner;
import com.logiflow.entity.ProcessingLog;
import com.logiflow.entity.Shipment;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.entity.ValidationError;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ProcessingLogRepository;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.repository.ValidationErrorRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies full Spring Boot context startup, Flyway V1 migration execution,
 * Hibernate schema validation (ddl-auto=validate), existence of all 6 core tables,
 * and repository persistence against MySQL 8 when DB_PASSWORD is provided.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties = {
    "app.jwt.secret=test-only-hs256-jwt-secret-key-at-least-32-bytes-long"
})
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class LogiFlowMySqlIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PartnerRepository partnerRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UploadJobRepository uploadJobRepository;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Autowired
    private ValidationErrorRepository validationErrorRepository;

    @Autowired
    private ProcessingLogRepository processingLogRepository;

    @Test
    void flywayV1AppliedAndAllSixCoreTablesExist() {
        Integer appliedV1Count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
            Integer.class
        );
        assertThat(appliedV1Count).isEqualTo(1);

        List<String> tables = jdbcTemplate.queryForList(
            "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
            String.class
        );
        assertThat(tables).contains(
            "partners",
            "users",
            "upload_jobs",
            "shipments",
            "validation_errors",
            "processing_logs"
        );
    }

    @Test
    void contextLoadsHibernateValidationPassesAndAllRepositoriesWork() {
        Partner partner = partnerRepository.save(
            new Partner("Integration Check Partner", "IT_CHECK_01", "it@logiflow.example")
        );
        User user = userRepository.save(
            new User("IT User", "it.user@logiflow.example", "placeholder_hash", UserRole.PARTNER_USER, partner)
        );
        UploadJob job = uploadJobRepository.save(
            new UploadJob(partner, "it_check.csv", FileStatus.QUEUED)
        );
        Shipment shipment = shipmentRepository.save(
            new Shipment(
                partner,
                job,
                "SHP-IT-001",
                "DEL",
                "BOM",
                new BigDecimal("10.250"),
                LocalDate.of(2026, 12, 13),
                ShipmentStatus.CREATED
            )
        );
        ValidationError error = validationErrorRepository.save(
            new ValidationError(job, 2, "SHP-BAD-002", "Sample validation check")
        );
        ProcessingLog logEntry = processingLogRepository.save(
            new ProcessingLog(job, LogLevel.INFO, "Integration verification log")
        );

        assertThat(partner.getId()).isNotNull();
        assertThat(user.getId()).isNotNull();
        assertThat(job.getId()).isNotNull();
        assertThat(shipment.getId()).isNotNull();
        assertThat(error.getId()).isNotNull();
        assertThat(logEntry.getId()).isNotNull();

        assertThat(partnerRepository.findByPartnerCode("IT_CHECK_01")).isPresent();
        assertThat(userRepository.findByEmail("it.user@logiflow.example")).isPresent();
        assertThat(shipmentRepository.existsByPartnerIdAndShipmentId(partner.getId(), "SHP-IT-001")).isTrue();
        assertThat(validationErrorRepository.findByUploadJobIdOrderByRowNumberAsc(job.getId())).hasSize(1);
        assertThat(processingLogRepository.findByUploadJobIdOrderByCreatedAtAsc(job.getId())).hasSize(1);
    }
}
