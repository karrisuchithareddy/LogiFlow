package com.logiflow.service;

import com.logiflow.config.BootstrapAdminProperties;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@EnableConfigurationProperties(BootstrapAdminProperties.class)
public class PlatformAdminBootstrapService {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminBootstrapService.class);
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final BootstrapAdminProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public PlatformAdminBootstrapService(
        BootstrapAdminProperties properties,
        UserRepository userRepository,
        PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void bootstrapIfConfigured() {
        String email = normalize(properties.getEmail());
        String rawPassword = properties.getPassword();
        boolean hasEmail = email != null && !email.isEmpty();
        boolean hasPassword = rawPassword != null && !rawPassword.isBlank();

        if (!hasEmail && !hasPassword) {
            log.info("Platform admin bootstrap skipped because bootstrap environment variables are not set.");
            return;
        }

        if (!hasEmail || !hasPassword) {
            throw new IllegalStateException(
                "Incomplete platform admin bootstrap configuration: both BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD must be provided."
            );
        }

        if (!email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
            throw new IllegalStateException(
                "Invalid platform admin bootstrap configuration: BOOTSTRAP_ADMIN_EMAIL must be a valid email address."
            );
        }

        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                "Invalid platform admin bootstrap configuration: BOOTSTRAP_ADMIN_PASSWORD must be at least 8 characters."
            );
        }

        if (userRepository.existsByRole(UserRole.PLATFORM_ADMIN)) {
            log.info("Platform admin bootstrap skipped: a PLATFORM_ADMIN account already exists.");
            return;
        }

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalStateException(
                "Cannot bootstrap PLATFORM_ADMIN: an account with the configured email already exists."
            );
        }

        String fullName = normalize(properties.getFullName());
        if (fullName == null || fullName.isEmpty()) {
            fullName = "Platform Administrator";
        }

        String encodedPassword = passwordEncoder.encode(rawPassword);
        User admin = new User(fullName, email.toLowerCase(), encodedPassword, UserRole.PLATFORM_ADMIN, null);
        admin.setActive(true);
        userRepository.save(admin);

        log.info("Initial PLATFORM_ADMIN account created for email={}.", admin.getEmail());
    }

    private String normalize(String value) {
        return value == null ? null : value.trim();
    }
}
