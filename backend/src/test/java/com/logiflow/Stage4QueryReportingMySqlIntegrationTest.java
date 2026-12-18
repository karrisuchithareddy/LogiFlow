package com.logiflow;

import com.logiflow.dto.UploadJobResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.Partner;
import com.logiflow.entity.UploadJob;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.JwtService;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.service.UploadProcessingCoordinator;
import com.logiflow.service.UploadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@TestPropertySource(properties = {
    "app.jwt.secret=test-only-hs256-jwt-secret-key-at-least-32-bytes-long",
    "app.jwt.expiration-ms=3600000"
})
class Stage4QueryReportingMySqlIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void registerUploadStorageDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload.storage-dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PartnerRepository partnerRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UploadJobRepository uploadJobRepository;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Autowired
    private UploadService uploadService;

    @Autowired
    private UploadProcessingCoordinator uploadProcessingCoordinator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void queriesFilteredShipmentsRejectionsUploadHistoryAndDashboardAggregatesInRealMySql() throws Exception {
        Partner partnerA = createUniquePartner("Query Partner A");
        Partner partnerB = createUniquePartner("Query Partner B");
        Partner partnerEmpty = createUniquePartner("Query Partner Empty");

        try {
            User userA = createPartnerUser("Partner A Admin", partnerA, UserRole.PARTNER_ADMIN);
            User userB = createPartnerUser("Partner B User", partnerB, UserRole.PARTNER_USER);
            User userEmpty = createPartnerUser("Empty Partner User", partnerEmpty, UserRole.PARTNER_USER);

            String tokenA = jwtService.generateToken(userA.getId(), userA.getEmail(), userA.getRole(), partnerA.getId());
            String tokenB = jwtService.generateToken(userB.getId(), userB.getEmail(), userB.getRole(), partnerB.getId());

            // Seed Partner A jobs: 1 COMPLETED, 1 COMPLETED_WITH_ERRORS, 1 FAILED
            authenticateAs(userA);
            UploadJobResponse jobA1 = uploadService.uploadCsv(new MockMultipartFile(
                "file",
                "a-clean.csv",
                "text/csv",
                ("shipment_id,origin,destination,weight,shipment_date,status\n"
                    + "SHP-A1,DEL,BOM,10.500,2026-12-10,CREATED\n"
                    + "SHP-A2,BLR,HYD,4.250,2026-12-15,DELIVERED\n").getBytes(StandardCharsets.UTF_8)
            ));
            uploadProcessingCoordinator.processUpload(jobA1.id());

            UploadJobResponse jobA2 = uploadService.uploadCsv(new MockMultipartFile(
                "file",
                "a-mixed.csv",
                "text/csv",
                ("shipment_id,origin,destination,weight,shipment_date,status\n"
                    + "SHP-A3,DEL,MAA,7.500,2026-12-18,IN_TRANSIT\n"
                    + "SHP-BAD,DEL,MAA,0,2026-12-18,CREATED\n"
                    + "SHP-A3,DEL,MAA,7.500,2026-12-18,IN_TRANSIT\n").getBytes(StandardCharsets.UTF_8)
            ));
            uploadProcessingCoordinator.processUpload(jobA2.id());

            uploadJobRepository.save(new UploadJob(partnerA, "a-failed.csv", FileStatus.FAILED));

            // Seed Partner B job with shipment SHP-B1
            authenticateAs(userB);
            UploadJobResponse jobB1 = uploadService.uploadCsv(new MockMultipartFile(
                "file",
                "b-only.csv",
                "text/csv",
                "shipment_id,origin,destination,weight,shipment_date,status\nSHP-B1,DEL,BOM,9.000,2026-12-18,CREATED\n"
                    .getBytes(StandardCharsets.UTF_8)
            ));
            uploadProcessingCoordinator.processUpload(jobB1.id());
            SecurityContextHolder.clearContext();

            Long partnerBShipmentDbId = shipmentRepository
                .findByPartnerIdAndShipmentId(partnerB.getId(), "SHP-B1")
                .orElseThrow()
                .getId();
            Long partnerAShipmentA1DbId = shipmentRepository
                .findByPartnerIdAndShipmentId(partnerA.getId(), "SHP-A1")
                .orElseThrow()
                .getId();

            // 1. Filtered GET /api/shipments for Partner A (ignores spoofed partnerId)
            mockMvc.perform(
                    get("/api/shipments")
                        .param("origin", "del")
                        .param("dateFrom", "2026-12-01")
                        .param("dateTo", "2026-12-18")
                        .param("partnerId", String.valueOf(partnerB.getId()))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].shipmentId").value("SHP-A3"))
                .andExpect(jsonPath("$[1].shipmentId").value("SHP-A1"));

            // Partial case-insensitive shipmentId + status filter
            mockMvc.perform(
                    get("/api/shipments")
                        .param("shipmentId", "shp-a2")
                        .param("status", "DELIVERED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].shipmentId").value("SHP-A2"));

            // 2. GET /api/shipments/{id}: own succeeds, Partner B's returns 404
            mockMvc.perform(
                    get("/api/shipments/" + partnerAShipmentA1DbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shipmentId").value("SHP-A1"));

            mockMvc.perform(
                    get("/api/shipments/" + partnerBShipmentDbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isNotFound());

            // 3. GET /api/uploads and /api/uploads/{id} and /rejections
            mockMvc.perform(
                    get("/api/uploads")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].originalFilename").value("a-failed.csv"));

            mockMvc.perform(
                    get("/api/uploads/" + jobA2.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileStatus").value("COMPLETED_WITH_ERRORS"))
                .andExpect(jsonPath("$.processingLogs").isNotEmpty());

            mockMvc.perform(
                    get("/api/uploads/" + jobA2.id() + "/rejections")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].rowNumber").value(3))
                .andExpect(jsonPath("$[0].shipmentId").value("SHP-BAD"))
                .andExpect(jsonPath("$[1].rowNumber").value(4))
                .andExpect(jsonPath("$[1].shipmentId").value("SHP-A3"));

            // Cross-partner upload detail & rejections return 404 without revealing existence
            mockMvc.perform(
                    get("/api/uploads/" + jobB1.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isNotFound());
            mockMvc.perform(
                    get("/api/uploads/" + jobB1.id() + "/rejections")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isNotFound());

            // 4. Dashboard summary accuracy in real MySQL
            mockMvc.perform(
                    get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalShipments").value(3))
                .andExpect(jsonPath("$.shipmentsByStatus.CREATED").value(1))
                .andExpect(jsonPath("$.shipmentsByStatus.IN_TRANSIT").value(1))
                .andExpect(jsonPath("$.shipmentsByStatus.DELIVERED").value(1))
                .andExpect(jsonPath("$.shipmentsByStatus.CANCELLED").value(0))
                .andExpect(jsonPath("$.totalUploadJobs").value(3))
                .andExpect(jsonPath("$.completedUploadJobs").value(1))
                .andExpect(jsonPath("$.completedWithErrorsUploadJobs").value(1))
                .andExpect(jsonPath("$.failedUploadJobs").value(1))
                .andExpect(jsonPath("$.totalRejectedRecords").value(2))
                .andExpect(jsonPath("$.recentUploadActivity", hasSize(3)));

            // Partner B sees only its 1 shipment
            mockMvc.perform(
                    get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalShipments").value(1))
                .andExpect(jsonPath("$.totalUploadJobs").value(1));

            // Empty partner sees cleanly zeroed metrics
            String tokenEmpty = jwtService.generateToken(
                userEmpty.getId(), userEmpty.getEmail(), userEmpty.getRole(), partnerEmpty.getId()
            );
            mockMvc.perform(
                    get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenEmpty)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalShipments").value(0))
                .andExpect(jsonPath("$.totalUploadJobs").value(0))
                .andExpect(jsonPath("$.totalRejectedRecords").value(0))
                .andExpect(jsonPath("$.recentUploadActivity", hasSize(0)));

            assertThat(shipmentRepository.findByPartnerIdAndShipmentId(partnerA.getId(), "SHP-B1")).isEmpty();
        } finally {
            cleanupPartnerData(partnerEmpty.getId());
            cleanupPartnerData(partnerB.getId());
            cleanupPartnerData(partnerA.getId());
        }
    }

    private Partner createUniquePartner(String name) {
        String code = "IT_Q4_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        return partnerRepository.save(new Partner(name, code, "ops-" + code.toLowerCase() + "@logiflow.example"));
    }

    private User createPartnerUser(String name, Partner partner, UserRole role) {
        String uniqueEmail = "user-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "@logiflow.example";
        return userRepository.save(new User(
            name,
            uniqueEmail,
            passwordEncoder.encode("TestPassword!123"),
            role,
            partner
        ));
    }

    private void authenticateAs(User user) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(
            user.getId(),
            user.getEmail(),
            null,
            user.getRole(),
            user.getPartner().getId(),
            true
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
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
        jdbcTemplate.update("DELETE FROM users WHERE partner_id = ?", partnerId);
        jdbcTemplate.update("DELETE FROM partners WHERE id = ?", partnerId);
    }
}
