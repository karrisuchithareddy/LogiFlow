package com.logiflow.controller;

import com.logiflow.config.PasswordConfig;
import com.logiflow.config.SecurityConfig;
import com.logiflow.config.TimeConfig;
import com.logiflow.exception.GlobalExceptionHandler;
import com.logiflow.repository.UserRepository;
import com.logiflow.security.CustomUserDetailsService;
import com.logiflow.security.JwtAuthenticationFilter;
import com.logiflow.security.JwtService;
import com.logiflow.security.RestAccessDeniedHandler;
import com.logiflow.security.RestAuthenticationEntryPoint;
import com.logiflow.service.HealthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = HealthController.class)
@Import({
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
    "app.jwt.secret=test-only-hs256-jwt-secret-key-at-least-32-bytes-long"
})
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void healthEndpointReturnsUpStatusWithoutExposingSecrets() throws Exception {
        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.service").value("logiflow-backend"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty())
            .andExpect(content().string(not(containsString("password"))))
            .andExpect(content().string(not(containsString("DB_"))));
    }
}
