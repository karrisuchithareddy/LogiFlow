package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.dto.ShipmentFilterCriteria;
import com.logiflow.dto.ShipmentResponse;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.security.TenantAuthorizationService;
import com.logiflow.service.ShipmentQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ShipmentController.class)
@Import({
    ShipmentQueryService.class,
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
class ShipmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private ShipmentRepository shipmentRepository;

    @MockitoBean
    private UserRepository userRepository;

    private String tokenFor(Long userId, String email, UserRole role, Long partnerId) {
        when(userRepository.existsByIdAndActiveTrue(userId)).thenReturn(true);
        return jwtService.generateToken(userId, email, role, partnerId);
    }

    @Test
    void listsFilteredShipmentsAndIgnoresClientPartnerIdParam() throws Exception {
        String partner5Token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        ShipmentResponse s1 = new ShipmentResponse(
            11L,
            5L,
            101L,
            "SHIP002",
            "BLR",
            "HYD",
            new BigDecimal("8.750"),
            LocalDate.of(2026, 12, 18),
            ShipmentStatus.IN_TRANSIT,
            Instant.parse("2026-12-18T11:00:00Z"),
            Instant.parse("2026-12-18T11:00:00Z")
        );
        when(shipmentRepository.findFilteredShipmentsByPartner(eq(5L), any(ShipmentFilterCriteria.class)))
            .thenReturn(List.of(s1));

        mockMvc.perform(
                get("/api/shipments")
                    .param("shipmentId", "SHIP")
                    .param("status", "IN_TRANSIT")
                    .param("origin", "BLR")
                    .param("destination", "HYD")
                    .param("dateFrom", "2026-12-01")
                    .param("dateTo", "2026-12-18")
                    .param("partnerId", "999")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].id").value(11))
            .andExpect(jsonPath("$[0].partnerId").value(5))
            .andExpect(jsonPath("$[0].shipmentId").value("SHIP002"))
            .andExpect(jsonPath("$[0].status").value("IN_TRANSIT"));

        verify(shipmentRepository).findFilteredShipmentsByPartner(eq(5L), eq(new ShipmentFilterCriteria(
            "SHIP",
            ShipmentStatus.IN_TRANSIT,
            "BLR",
            "HYD",
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 18)
        )));
    }

    @Test
    void handlesEmptyDatasetAndInvalidFilters() throws Exception {
        String partner5Token = tokenFor(21L, "admin@acme.example", UserRole.PARTNER_ADMIN, 5L);
        when(shipmentRepository.findFilteredShipmentsByPartner(eq(5L), any(ShipmentFilterCriteria.class)))
            .thenReturn(List.of());

        mockMvc.perform(
                get("/api/shipments")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(
                get("/api/shipments")
                    .param("status", "NOT_A_STATUS")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(
                get("/api/shipments")
                    .param("dateFrom", "2026-12-20")
                    .param("dateTo", "2026-12-10")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(
                get("/api/shipments")
                    .param("dateFrom", "invalid-date")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void enforcesShipmentSingleItemIsolationAndAuthRoles() throws Exception {
        String partner5Token = tokenFor(20L, "user@acme.example", UserRole.PARTNER_USER, 5L);
        String platformAdminToken = tokenFor(1L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        ShipmentResponse ownShipment = new ShipmentResponse(
            10L,
            5L,
            101L,
            "SHIP001",
            "DEL",
            "BOM",
            new BigDecimal("12.500"),
            LocalDate.of(2026, 12, 18),
            ShipmentStatus.CREATED,
            Instant.parse("2026-12-18T10:00:00Z"),
            Instant.parse("2026-12-18T10:00:00Z")
        );
        when(shipmentRepository.findProjectedByIdAndPartnerId(10L, 5L)).thenReturn(Optional.of(ownShipment));
        when(shipmentRepository.findProjectedByIdAndPartnerId(900L, 5L)).thenReturn(Optional.empty());

        mockMvc.perform(
                get("/api/shipments/10")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(10))
            .andExpect(jsonPath("$.shipmentId").value("SHIP001"));

        // Missing or cross-partner shipment both return 404 without revealing existence
        mockMvc.perform(
                get("/api/shipments/900")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner5Token)
            )
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.message").value("Shipment not found."));

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/shipments"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/shipments/10"))
            .andExpect(status().isUnauthorized());

        // PLATFORM_ADMIN -> 403
        mockMvc.perform(
                get("/api/shipments")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden());
        mockMvc.perform(
                get("/api/shipments/10")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + platformAdminToken)
            )
            .andExpect(status().isForbidden());

        verify(shipmentRepository).findProjectedByIdAndPartnerId(10L, 5L);
        verify(shipmentRepository).findProjectedByIdAndPartnerId(900L, 5L);
        verifyNoMoreInteractions(shipmentRepository);
    }
}
