package com.logiflow.config;

import com.logiflow.service.PlatformAdminBootstrapService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class PlatformAdminBootstrapRunner implements ApplicationRunner {

    private final PlatformAdminBootstrapService bootstrapService;

    public PlatformAdminBootstrapRunner(PlatformAdminBootstrapService bootstrapService) {
        this.bootstrapService = bootstrapService;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrapService.bootstrapIfConfigured();
    }
}
