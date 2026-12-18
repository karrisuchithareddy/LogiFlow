package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.dto.ShipmentStatusCount;
import com.logiflow.dto.UploadJobAggregateProjection;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.entity.FileStatus;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UploadJobRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.security.TenantAuthorizationService;
import com.logiflow.service.DashboardService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DashboardController.class)
@Import({
    DashboardService.class,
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
    "app.jwt.expiration-ms=3600000"
})
class DashboardControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private ShipmentRepository shipmentRepository;

    @MockitoBean
    private UploadJobRepository uploadJobRepository;

    @MockitoBean
    private UserRepository userRepository;

    private String tokenFor(Long userId, String email, UserRole role, Long partnerId) {
        when(userRepository.existsByIdAndActiveTrue(userId)).thenReturn(true);
        return jwtService.generateToken(userId, email, role, partnerId);
    }

    @Test
    void returnsPartnerScopedDashboardMetricsAndIgnoresClientPartnerId() throws Exception {
        String partner5Token = tokenFor(20L, "admin@acme.example", UserRole.PARTNER_ADMIN, 5L);

        when(shipmentRepository.countShipmentsByStatusForPartner(5L)).thenReturn(List.of(
            new ShipmentStatusCount(ShipmentStatus.CREATED, 3L),
            new ShipmentStatusCount(ShipmentStatus.IN_TRANSIT, 2L)
        ));
        when(uploadJobRepository.aggregateUploadJobMetricsForPartner(5L)).thenReturn(
            new UploadJobAggregateProjection(4L, 2L, 1L, 1L, 5L)
        );
        when(uploadJobRepository.findSummariesByPartnerId(5L, PageRequest.of(0, 5))).thenReturn(List.of(
            new UploadJobSummaryResponse(
                101L,
                5L,
                "batch.csv",
                FileStatus.COMPLETED_WITH_ERRORS,
                4,
                2,
                2,
                1,
                Instant.parse("2026-12-18T10:00:00Z"),
                Instant.parse("2026-12-18T10:01:00Z")
            )
        ));

        mockMvc.perform(
                get("/api/dashboard/summary")
                    .param("partnerId", "999")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalShipments").value(5))
            .andExpect(jsonPath("$.shipmentsByStatus.CREATED").value(3))
            .andExpect(jsonPath("$.shipmentsByStatus.IN_TRANSIT").value(2))
            .andExpect(jsonPath("$.shipmentsByStatus.DELIVERED").value(0))
            .andExpect(jsonPath("$.shipmentsByStatus.CANCELLED").value(0))
            .andExpect(jsonPath("$.totalUploadJobs").value(4))
            .andExpect(jsonPath("$.completedUploadJobs").value(2))
            .andExpect(jsonPath("$.completedWithErrorsUploadJobs").value(1))
            .andExpect(jsonPath("$.failedUploadJobs").value(1))
            .andExpect(jsonPath("$.totalRejectedRecords").value(5))
            .andExpect(jsonPath("$.recentUploadActivity", hasSize(1)))
            .andExpect(jsonPath("$.recentUploadActivity[0].originalFilename").value("batch.csv"));

        verify(shipmentRepository).countShipmentsByStatusForPartner(5L);
        verify(uploadJobRepository).aggregateUploadJobMetricsForPartner(5L);
    }

    @Test
    void enforcesAuthRolesAndHandlesEmptyDashboardDataset() throws Exception {
        String partner8Token = tokenFor(30L, "user@beta.example", UserRole.PARTNER_USER, 8L);
        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        when(shipmentRepository.countShipmentsByStatusForPartner(8L)).thenReturn(List.of());
        when(uploadJobRepository.aggregateUploadJobMetricsForPartner(8L)).thenReturn(
            new UploadJobAggregateProjection(0L, 0L, 0L, 0L, 0L)
        );
        when(uploadJobRepository.findSummariesByPartnerId(8L, PageRequest.of(0, 5))).thenReturn(List.of());

        mockMvc.perform(
                get("/api/dashboard/summary")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner8Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalShipments").value(0))
            .andExpect(jsonPath("$.totalUploadJobs").value(0))
            .andExpect(jsonPath("$.recentUploadActivity", hasSize(0)));

        mockMvc.perform(get("/api/dashboard/summary"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(
                get("/api/dashboard/summary")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden());
    }
}
