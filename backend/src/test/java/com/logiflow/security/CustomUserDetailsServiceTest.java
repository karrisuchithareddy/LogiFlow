package com.logiflow.security;

import com.logiflow.entity.Partner;
import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import com.logiflow.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CustomUserDetailsService userDetailsService;

    @Test
    void loadsActivePartnerUserWithNormalizedEmail() {
        Partner partner = new Partner("Acme Logistics", "ACME_01", "ops@acme.example");
        ReflectionTestUtils.setField(partner, "id", 12L);

        User user = new User("Alice Ops", "alice@acme.example", "$2a$10$hash", UserRole.PARTNER_USER, partner);
        ReflectionTestUtils.setField(user, "id", 5L);
        user.setActive(true);

        when(userRepository.findByEmailIgnoreCase("alice@acme.example")).thenReturn(Optional.of(user));

        UserDetails loaded = userDetailsService.loadUserByUsername("  alice@acme.example  ");

        assertThat(loaded).isInstanceOf(LogiFlowUserDetails.class);
        LogiFlowUserDetails details = (LogiFlowUserDetails) loaded;
        assertThat(details.getId()).isEqualTo(5L);
        assertThat(details.getEmail()).isEqualTo("alice@acme.example");
        assertThat(details.getRole()).isEqualTo(UserRole.PARTNER_USER);
        assertThat(details.getPartnerId()).isEqualTo(12L);
        assertThat(details.isEnabled()).isTrue();
        assertThat(details.getAuthorities()).extracting("authority").containsExactly("ROLE_PARTNER_USER");
    }

    @Test
    void throwsUsernameNotFoundWhenEmailMissingOrUnknown() {
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("  "))
            .isInstanceOf(UsernameNotFoundException.class);

        when(userRepository.findByEmailIgnoreCase("unknown@logiflow.example")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("unknown@logiflow.example"))
            .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void rejectsPartnerRoleWithoutPartnerAssociation() {
        User brokenUser = new User("Broken User", "broken@acme.example", "$2a$10$hash", UserRole.PARTNER_ADMIN, null);
        ReflectionTestUtils.setField(brokenUser, "id", 9L);

        when(userRepository.findByEmailIgnoreCase("broken@acme.example")).thenReturn(Optional.of(brokenUser));

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("broken@acme.example"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("partner");
    }
}
