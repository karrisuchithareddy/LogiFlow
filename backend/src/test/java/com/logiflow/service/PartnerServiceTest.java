package com.logiflow.service;

import com.logiflow.dto.CreatePartnerRequest;
import com.logiflow.dto.PartnerResponse;
import com.logiflow.entity.Partner;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.DuplicateResourceException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PartnerServiceTest {

    @Mock
    private PartnerRepository partnerRepository;

    @Mock
    private PartnerCodeGenerator partnerCodeGenerator;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(Long userId, UserRole role, Long partnerId) {
        LogiFlowUserDetails principal = new LogiFlowUserDetails(
            userId,
            "user" + userId + "@logiflow.example",
            null,
            role,
            partnerId,
            true
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @Test
    void enforcesPlatformAdminAuthorizationInsideServiceLayer() {
        PartnerService partnerService = new PartnerService(
            partnerRepository,
            partnerCodeGenerator,
            tenantAuthorizationService
        );

        authenticateAs(20L, UserRole.PARTNER_ADMIN, 5L);

        assertThatThrownBy(() -> partnerService.createPartner(new CreatePartnerRequest("Acme", "ops@acme.example")))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(partnerService::listPartners)
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> partnerService.getPartnerById(99L))
            .isInstanceOf(AccessDeniedException.class);

        verify(partnerRepository, never()).save(any());
        verify(partnerRepository, never()).findAllByOrderByCreatedAtDesc();
        verify(partnerRepository, never()).findById(99L);
    }

    @Test
    void createsPartnerWithGeneratedCodeAndHandlesDuplicatePartnerCode() {
        PartnerService partnerService = new PartnerService(
            partnerRepository,
            partnerCodeGenerator,
            tenantAuthorizationService
        );
        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);

        when(partnerCodeGenerator.generate("Acme Freight")).thenReturn("ACME_FREIGHT_A1B2C3");
        when(partnerRepository.existsByPartnerCode("ACME_FREIGHT_A1B2C3")).thenReturn(false);
        when(partnerRepository.save(any(Partner.class))).thenAnswer(invocation -> {
            Partner saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 15L);
            return saved;
        });

        PartnerResponse response = partnerService.createPartner(
            new CreatePartnerRequest("  Acme Freight ", "OPS@ACME.EXAMPLE")
        );

        assertThat(response.id()).isEqualTo(15L);
        assertThat(response.name()).isEqualTo("Acme Freight");
        assertThat(response.partnerCode()).isEqualTo("ACME_FREIGHT_A1B2C3");
        assertThat(response.contactEmail()).isEqualTo("ops@acme.example");

        // Verify duplicate partner code protection (collision + DataIntegrityViolationException)
        when(partnerRepository.existsByPartnerCode("ACME_FREIGHT_A1B2C3")).thenReturn(true);
        assertThatThrownBy(() -> partnerService.createPartner(new CreatePartnerRequest("Acme Freight", "ops@acme.example")))
            .isInstanceOf(DuplicateResourceException.class);

        when(partnerRepository.existsByPartnerCode("ACME_FREIGHT_A1B2C3")).thenReturn(false);
        when(partnerRepository.save(any(Partner.class))).thenThrow(new DataIntegrityViolationException("uk_partners_partner_code"));
        assertThatThrownBy(() -> partnerService.createPartner(new CreatePartnerRequest("Acme Freight", "ops@acme.example")))
            .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void partnerUserCanRetrieveOwnPartnerViaService() {
        PartnerService partnerService = new PartnerService(
            partnerRepository,
            partnerCodeGenerator,
            tenantAuthorizationService
        );
        authenticateAs(30L, UserRole.PARTNER_USER, 8L);

        Partner ownPartner = new Partner("BlueLine Logistics", "BLUELINE_123456", "ops@blueline.example");
        ReflectionTestUtils.setField(ownPartner, "id", 8L);
        when(partnerRepository.findById(8L)).thenReturn(Optional.of(ownPartner));

        PartnerResponse response = partnerService.getPartnerById(8L);

        assertThat(response.id()).isEqualTo(8L);
        assertThat(response.partnerCode()).isEqualTo("BLUELINE_123456");
    }
}
