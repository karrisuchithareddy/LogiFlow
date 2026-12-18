package com.logiflow.security;

import com.logiflow.entity.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantAuthorizationServiceTest {

    private final TenantAuthorizationService service = new TenantAuthorizationService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(Long userId, String email, UserRole role, Long partnerId, boolean active) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(userId, email, null, role, partnerId, active);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @Test
    void rejectsUnauthenticatedOrInactivePrincipal() {
        assertThatThrownBy(service::getCurrentPrincipal)
            .isInstanceOf(BadCredentialsException.class);

        authenticateAs(1L, "inactive@acme.example", UserRole.PARTNER_USER, 5L, false);
        assertThatThrownBy(service::getCurrentPrincipal)
            .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void allowsPlatformAdminAcrossPartnersAndRejectsPartnerUsersOnAdminOperations() {
        authenticateAs(1L, "admin@logiflow.example", UserRole.PLATFORM_ADMIN, null, true);
        service.requirePlatformAdmin();
        service.requirePartnerAccess(99L);
        assertThat(service.resolveAuthorizedPartnerId(99L)).isEqualTo(99L);

        authenticateAs(2L, "padmin@acme.example", UserRole.PARTNER_ADMIN, 7L, true);
        assertThatThrownBy(service::requirePlatformAdmin)
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void enforcesPartnerIsolationAndPreventsPartnerIdSpoofing() {
        authenticateAs(3L, "user@acme.example", UserRole.PARTNER_USER, 12L, true);

        service.requirePartnerAccess(12L);
        assertThat(service.resolveAuthorizedPartnerId(null)).isEqualTo(12L);
        assertThat(service.resolveAuthorizedPartnerId(12L)).isEqualTo(12L);

        assertThatThrownBy(() -> service.requirePartnerAccess(99L))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.resolveAuthorizedPartnerId(99L))
            .isInstanceOf(AccessDeniedException.class);
    }
}
