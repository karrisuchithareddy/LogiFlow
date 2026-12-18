package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.entity.Partner;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.service.AuthService;
import com.logiflow.service.HealthService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
    AuthController.class,
    HealthController.class,
    AuthControllerTest.TestProtectedAdminController.class
})
@Import({
    AuthControllerTest.TestProtectedAdminController.class,
    AuthService.class,
    HealthService.class,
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
    "app.jwt.secret=" + AuthControllerTest.TEST_JWT_SECRET,
    "app.jwt.expiration-ms=3600000"
})
class AuthControllerTest {

    static final String TEST_JWT_SECRET = "test-only-hs256-jwt-secret-key-at-least-32-bytes-long";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @RestController
    static class TestProtectedAdminController {

        @PreAuthorize("hasRole('PLATFORM_ADMIN')")
        @GetMapping("/api/test-admin-only")
        String adminOnly() {
            return "ok";
        }
    }

    private User buildPartnerUser(Long userId, String email, String rawPassword, UserRole role, Long partnerId, boolean active) {
        Partner partner = null;
        if (partnerId != null) {
            partner = new Partner("Partner " + partnerId, "PRT_" + partnerId, "ops" + partnerId + "@partner.example");
            ReflectionTestUtils.setField(partner, "id", partnerId);
        }
        String hash = passwordEncoder.encode(rawPassword);
        User user = new User("Test User", email, hash, role, partner);
        ReflectionTestUtils.setField(user, "id", userId);
        user.setActive(active);
        return user;
    }

    @Test
    void loginSucceedsAndReturnsJwtAndSafeUserDetails() throws Exception {
        User user = buildPartnerUser(11L, "admin@acme.example", "SecretPass#123", UserRole.PARTNER_ADMIN, 4L, true);
        when(userRepository.findByEmailIgnoreCase("admin@acme.example")).thenReturn(Optional.of(user));

        mockMvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"admin@acme.example\",\"password\":\"SecretPass#123\"}")
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.expiresInSeconds").value(3600))
            .andExpect(jsonPath("$.user.id").value(11))
            .andExpect(jsonPath("$.user.email").value("admin@acme.example"))
            .andExpect(jsonPath("$.user.role").value("PARTNER_ADMIN"))
            .andExpect(jsonPath("$.user.partnerId").value(4))
            .andExpect(content().string(not(containsString("passwordHash"))))
            .andExpect(content().string(not(containsString("SecretPass#123"))));
    }

    @Test
    void loginReturnsUnauthorizedForUnknownEmail() throws Exception {
        when(userRepository.findByEmailIgnoreCase("missing@acme.example")).thenReturn(Optional.empty());

        mockMvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"missing@acme.example\",\"password\":\"SecretPass#123\"}")
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.message").value("Invalid credentials or inactive user account."));
    }

    @Test
    void loginReturnsUnauthorizedForIncorrectPassword() throws Exception {
        User user = buildPartnerUser(12L, "ops@acme.example", "CorrectPass#123", UserRole.PARTNER_USER, 4L, true);
        when(userRepository.findByEmailIgnoreCase("ops@acme.example")).thenReturn(Optional.of(user));

        mockMvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"ops@acme.example\",\"password\":\"WrongPass#999\"}")
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.message").value("Invalid credentials or inactive user account."));
    }

    @Test
    void loginReturnsUnauthorizedForInactiveUser() throws Exception {
        User inactiveUser = buildPartnerUser(13L, "disabled@acme.example", "CorrectPass#123", UserRole.PARTNER_USER, 4L, false);
        when(userRepository.findByEmailIgnoreCase("disabled@acme.example")).thenReturn(Optional.of(inactiveUser));

        mockMvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"disabled@acme.example\",\"password\":\"CorrectPass#123\"}")
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meReturnsCurrentUserWhenTokenIsValidAndUserIsActive() throws Exception {
        String token = jwtService.generateToken(21L, "platform@logiflow.example", UserRole.PLATFORM_ADMIN, null);
        when(userRepository.existsByIdAndActiveTrue(21L)).thenReturn(true);

        mockMvc.perform(
                get("/api/auth/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(21))
            .andExpect(jsonPath("$.email").value("platform@logiflow.example"))
            .andExpect(jsonPath("$.role").value("PLATFORM_ADMIN"))
            .andExpect(jsonPath("$.partnerId").isEmpty())
            .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void meReturnsUnauthorizedWhenTokenIsMissing() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meReturnsUnauthorizedWhenTokenIsInvalid() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.valid.jwt")
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meReturnsUnauthorizedWhenTokenIsExpired() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(TEST_JWT_SECRET.getBytes(StandardCharsets.UTF_8));
        Instant past = Instant.now().minusSeconds(120);
        String expiredToken = Jwts.builder()
            .subject("expired@acme.example")
            .claim("userId", 31L)
            .claim("role", UserRole.PARTNER_USER.name())
            .claim("partnerId", 9L)
            .issuedAt(Date.from(past.minusSeconds(60)))
            .expiration(Date.from(past))
            .signWith(key, Jwts.SIG.HS256)
            .compact();

        mockMvc.perform(
                get("/api/auth/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken)
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meReturnsUnauthorizedWhenUserIsDeactivatedAfterTokenIssued() throws Exception {
        String token = jwtService.generateToken(41L, "deactivated@acme.example", UserRole.PARTNER_USER, 8L);
        when(userRepository.existsByIdAndActiveTrue(41L)).thenReturn(false);

        mockMvc.perform(
                get("/api/auth/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            )
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void returnsForbiddenWhenAuthenticatedUserLacksRequiredRole() throws Exception {
        String partnerUserToken = jwtService.generateToken(51L, "user@acme.example", UserRole.PARTNER_USER, 8L);
        when(userRepository.existsByIdAndActiveTrue(51L)).thenReturn(true);

        mockMvc.perform(
                get("/api/test-admin-only")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + partnerUserToken)
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.message").value("You do not have permission to access this resource."));
    }

    @Test
    void healthEndpointRemainsAccessibleWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }
}
