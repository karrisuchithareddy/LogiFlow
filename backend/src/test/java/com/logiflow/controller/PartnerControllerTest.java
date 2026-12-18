package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.entity.Partner;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.security.TenantAuthorizationService;
import com.logiflow.service.PartnerCodeGenerator;
import com.logiflow.service.PartnerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PartnerController.class)
@Import({
    PartnerService.class,
    PartnerCodeGenerator.class,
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
class PartnerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private PartnerRepository partnerRepository;

    @MockitoBean
    private UserRepository userRepository;

    private String tokenFor(Long userId, String email, UserRole role, Long partnerId) {
        when(userRepository.existsByIdAndActiveTrue(userId)).thenReturn(true);
        return jwtService.generateToken(userId, email, role, partnerId);
    }

    @Test
    void platformAdminCreatesPartnerAndBackendGeneratesUniquePartnerCode() throws Exception {
        String adminToken = tokenFor(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        when(partnerRepository.existsByPartnerCode(any())).thenReturn(false);
        when(partnerRepository.save(any(Partner.class))).thenAnswer(invocation -> {
            Partner saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        // Client attempts to supply partnerCode and id, which must not override backend generation
        mockMvc.perform(
                post("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"id\":999,\"partnerCode\":\"SPOOFED\",\"name\":\"Acme Freight\",\"contactEmail\":\"ops@acme.example\"}")
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(10))
            .andExpect(jsonPath("$.name").value("Acme Freight"))
            .andExpect(jsonPath("$.partnerCode").value(startsWith("ACME_FREIGHT_")))
            .andExpect(jsonPath("$.contactEmail").value("ops@acme.example"))
            .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void platformAdminListsAndRetrievesPartners() throws Exception {
        String adminToken = tokenFor(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        Partner p1 = new Partner("Acme Freight", "ACME_FREIGHT_111111", "ops@acme.example");
        ReflectionTestUtils.setField(p1, "id", 1L);
        Partner p2 = new Partner("Swift Cargo", "SWIFT_CARGO_222222", "ops@swift.example");
        ReflectionTestUtils.setField(p2, "id", 2L);

        when(partnerRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(p2, p1));
        when(partnerRepository.findById(2L)).thenReturn(Optional.of(p2));

        mockMvc.perform(
                get("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].partnerCode").value("SWIFT_CARGO_222222"));

        mockMvc.perform(
                get("/api/partners/2")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(2))
            .andExpect(jsonPath("$.name").value("Swift Cargo"));
    }

    @Test
    void partnerUsersCannotCreatePartnersOrListAllPartnersEvenWithSpoofedPayload() throws Exception {
        String partnerAdminToken = tokenFor(2L, "padmin@acme.example", UserRole.PARTNER_ADMIN, 5L);
        String partnerUserToken = tokenFor(3L, "puser@acme.example", UserRole.PARTNER_USER, 5L);

        mockMvc.perform(
                post("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerAdminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"partnerId\":1,\"name\":\"Spoof Co\",\"contactEmail\":\"spoof@acme.example\"}")
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(
                post("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerUserToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"partnerId\":1,\"name\":\"Spoof Co\",\"contactEmail\":\"spoof@acme.example\"}")
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(
                get("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerAdminToken)
            )
            .andExpect(status().isForbidden());

        mockMvc.perform(
                get("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerUserToken)
            )
            .andExpect(status().isForbidden());

        verify(partnerRepository, never()).save(any());
        verify(partnerRepository, never()).findAllByOrderByCreatedAtDesc();
    }

    @Test
    void partnerUsersCanRetrieveOwnPartnerAndCannotRetrieveAnotherPartner() throws Exception {
        String partnerUserToken = tokenFor(3L, "puser@acme.example", UserRole.PARTNER_USER, 5L);
        String partnerAdminToken = tokenFor(2L, "padmin@acme.example", UserRole.PARTNER_ADMIN, 5L);

        Partner ownPartner = new Partner("Acme Freight", "ACME_FREIGHT_555555", "ops@acme.example");
        ReflectionTestUtils.setField(ownPartner, "id", 5L);
        when(partnerRepository.findById(5L)).thenReturn(Optional.of(ownPartner));

        mockMvc.perform(
                get("/api/partners/5")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerUserToken)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(5))
            .andExpect(jsonPath("$.partnerCode").value("ACME_FREIGHT_555555"));

        mockMvc.perform(
                get("/api/partners/5")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerAdminToken)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(5));

        mockMvc.perform(
                get("/api/partners/99")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerUserToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(
                get("/api/partners/99")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerAdminToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        verify(partnerRepository, never()).findById(99L);
    }

    @Test
    void rejectsUnauthenticatedInvalidDataAndDuplicatePartnerCode() throws Exception {
        mockMvc.perform(get("/api/partners"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        String adminToken = tokenFor(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null);

        mockMvc.perform(
                post("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"\",\"contactEmail\":\"not-an-email\"}")
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.fieldErrors", hasSize(2)));

        when(partnerRepository.existsByPartnerCode(any())).thenReturn(false);
        when(partnerRepository.save(any(Partner.class)))
            .thenThrow(new DataIntegrityViolationException("uk_partners_partner_code"));

        mockMvc.perform(
                post("/api/partners")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Acme Freight\",\"contactEmail\":\"ops@acme.example\"}")
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));
    }
}
