package com.logiflow.service;

import com.logiflow.dto.HealthResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

@Service
public class HealthService {

    private final Clock clock;
    private final String applicationName;

    public HealthService(
        Clock clock,
        @Value("${spring.application.name:logiflow-backend}") String applicationName
    ) {
        this.clock = clock;
        this.applicationName = applicationName;
    }

    public HealthResponse getHealth() {
        return new HealthResponse("UP", applicationName, Instant.now(clock));
    }
}
