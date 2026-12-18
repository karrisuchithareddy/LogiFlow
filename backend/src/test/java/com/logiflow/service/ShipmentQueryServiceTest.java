package com.logiflow.service;

import com.logiflow.dto.ShipmentFilterCriteria;
import com.logiflow.dto.ShipmentResponse;
import com.logiflow.entity.ShipmentStatus;
import com.logiflow.entity.UserRole;
import com.logiflow.exception.InvalidQueryFilterException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.ShipmentRepository;
import com.logiflow.security.LogiFlowUserDetails;
import com.logiflow.security.TenantAuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShipmentQueryServiceTest {

    @Mock
    private ShipmentRepository shipmentRepository;

    private final TenantAuthorizationService tenantAuthorizationService = new TenantAuthorizationService();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private ShipmentQueryService createService() {
        return new ShipmentQueryService(tenantAuthorizationService, shipmentRepository);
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
    void normalizesFiltersAndQueriesOnlyAuthenticatedPartnerShipments() {
        authenticateAs(20L, UserRole.PARTNER_USER, 5L);
        ShipmentResponse expected = new ShipmentResponse(
            10L,
            5L,
            101L,
            "SHIP001",
            "DEL",
            "BOM",
            new BigDecimal("12.500"),
            LocalDate.of(2026, 12, 18),
            ShipmentStatus.CREATED,
            Instant.parse("2026-12-18T10:00:00Z"),
            Instant.parse("2026-12-18T10:00:00Z")
        );
        when(shipmentRepository.findFilteredShipmentsByPartner(eq(5L), any(ShipmentFilterCriteria.class)))
            .thenReturn(List.of(expected));

        List<ShipmentResponse> actual = createService().listShipments(
            "  SHIP001 ",
            " created ",
            " DEL ",
            " ",
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 18)
        );

        assertThat(actual).containsExactly(expected);

        ArgumentCaptor<ShipmentFilterCriteria> criteriaCaptor = ArgumentCaptor.forClass(ShipmentFilterCriteria.class);
        verify(shipmentRepository).findFilteredShipmentsByPartner(eq(5L), criteriaCaptor.capture());
        ShipmentFilterCriteria captured = criteriaCaptor.getValue();
        assertThat(captured.shipmentId()).isEqualTo("SHIP001");
        assertThat(captured.status()).isEqualTo(ShipmentStatus.CREATED);
        assertThat(captured.origin()).isEqualTo("DEL");
        assertThat(captured.destination()).isNull();
        assertThat(captured.dateFrom()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(captured.dateTo()).isEqualTo(LocalDate.of(2026, 12, 18));
    }

    @Test
    void rejectsInvalidStatusAndInvertedDateRangeBeforeQuerying() {
        authenticateAs(20L, UserRole.PARTNER_ADMIN, 5L);
        ShipmentQueryService service = createService();

        assertThatThrownBy(() -> service.listShipments(null, "UNKNOWN_STATUS", null, null, null, null))
            .isInstanceOf(InvalidQueryFilterException.class)
            .hasMessageContaining("Allowed values");

        assertThatThrownBy(() -> service.listShipments(
            null,
            null,
            null,
            null,
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2026, 12, 10)
        ))
            .isInstanceOf(InvalidQueryFilterException.class)
            .hasMessageContaining("dateFrom");

        verifyNoInteractions(shipmentRepository);
    }

    @Test
    void returnsNotFoundForMissingOrCrossPartnerShipmentAndDeniesPlatformAdmin() {
        ShipmentQueryService service = createService();

        authenticateAs(1L, UserRole.PLATFORM_ADMIN, null);
        assertThatThrownBy(() -> service.listShipments(null, null, null, null, null, null))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getShipmentById(10L))
            .isInstanceOf(AccessDeniedException.class);

        authenticateAs(20L, UserRole.PARTNER_USER, 5L);
        when(shipmentRepository.findProjectedByIdAndPartnerId(999L, 5L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getShipmentById(999L))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Shipment not found.");
    }
}
