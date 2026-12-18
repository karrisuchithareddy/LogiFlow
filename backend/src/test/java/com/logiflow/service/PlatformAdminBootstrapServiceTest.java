package com.logiflow.service;

import com.logiflow.config.BootstrapAdminProperties;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminBootstrapServiceTest {

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private PlatformAdminBootstrapService createService(String email, String password, String fullName) {
        BootstrapAdminProperties properties = new BootstrapAdminProperties();
        properties.setEmail(email);
        properties.setPassword(password);
        properties.setFullName(fullName);
        return new PlatformAdminBootstrapService(properties, userRepository, passwordEncoder);
    }

    @Test
    void skipsCleanlyWhenBootstrapEnvVarsAreUnset() {
        PlatformAdminBootstrapService service = createService("", "", "Platform Administrator");

        service.bootstrapIfConfigured();

        verifyNoInteractions(userRepository);
    }

    @Test
    void failsClearlyWithoutExposingSecretsWhenConfigurationIsIncomplete() {
        PlatformAdminBootstrapService missingPassword = createService("admin@logiflow.example", "", "Admin");
        assertThatThrownBy(missingPassword::bootstrapIfConfigured)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("BOOTSTRAP_ADMIN_EMAIL")
            .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD");

        PlatformAdminBootstrapService shortPassword = createService("admin@logiflow.example", "short", "Admin");
        assertThatThrownBy(shortPassword::bootstrapIfConfigured)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("at least 8 characters")
            .hasMessageNotContaining("short");

        verifyNoInteractions(userRepository);
    }

    @Test
    void createsFirstPlatformAdminWithBCryptHashAndNullPartner() {
        PlatformAdminBootstrapService service = createService(
            "  Admin@LogiFlow.Example ",
            "BootstrapPass#123",
            "Root Platform Admin"
        );
        when(userRepository.existsByRole(UserRole.PLATFORM_ADMIN)).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("Admin@LogiFlow.Example")).thenReturn(false);

        service.bootstrapIfConfigured();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        User saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo("admin@logiflow.example");
        assertThat(saved.getFullName()).isEqualTo("Root Platform Admin");
        assertThat(saved.getRole()).isEqualTo(UserRole.PLATFORM_ADMIN);
        assertThat(saved.getPartner()).isNull();
        assertThat(saved.getActive()).isTrue();
        assertThat(saved.getPasswordHash()).isNotEqualTo("BootstrapPass#123");
        assertThat(passwordEncoder.matches("BootstrapPass#123", saved.getPasswordHash())).isTrue();
    }

    @Test
    void doesNotDuplicateOrOverwriteExistingPlatformAdmin() {
        PlatformAdminBootstrapService service = createService(
            "newadmin@logiflow.example",
            "BootstrapPass#123",
            "New Admin"
        );
        when(userRepository.existsByRole(UserRole.PLATFORM_ADMIN)).thenReturn(true);

        service.bootstrapIfConfigured();

        verify(userRepository, never()).save(any());
    }

    @Test
    void failsWithoutOverwritingWhenEmailAlreadyExistsUnderAnotherRole() {
        PlatformAdminBootstrapService service = createService(
            "partner@acme.example",
            "BootstrapPass#123",
            "Admin"
        );
        when(userRepository.existsByRole(UserRole.PLATFORM_ADMIN)).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("partner@acme.example")).thenReturn(true);

        assertThatThrownBy(service::bootstrapIfConfigured)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("already exists");

        verify(userRepository, never()).save(any());
    }
}
