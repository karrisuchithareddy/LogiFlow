package com.logiflow.security;

import com.logiflow.entity.UserRole;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class TenantAuthorizationService {

    public LogiFlowUserDetails getCurrentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
            || !authentication.isAuthenticated()
            || !(authentication.getPrincipal() instanceof LogiFlowUserDetails principal)) {
            throw new BadCredentialsException("Authenticated user principal is required.");
        }
        if (principal.getId() == null || !principal.isActive()) {
            throw new BadCredentialsException("Authenticated user account is inactive or invalid.");
        }
        validateRoleAndPartnerConsistency(principal);
        return principal;
    }

    public void requirePlatformAdmin() {
        LogiFlowUserDetails principal = getCurrentPrincipal();
        if (principal.getRole() != UserRole.PLATFORM_ADMIN) {
            throw new AccessDeniedException("Platform administrator access is required.");
        }
    }

    public Long requirePartnerMember() {
        LogiFlowUserDetails principal = getCurrentPrincipal();
        if (principal.getRole() != UserRole.PARTNER_ADMIN && principal.getRole() != UserRole.PARTNER_USER) {
            throw new AccessDeniedException("Partner user access is required.");
        }
        return principal.getPartnerId();
    }

    public void requirePartnerAccess(Long targetPartnerId) {
        LogiFlowUserDetails principal = getCurrentPrincipal();
        if (targetPartnerId == null || targetPartnerId <= 0) {
            throw new AccessDeniedException("Valid target partner ID is required.");
        }
        if (principal.getRole() == UserRole.PLATFORM_ADMIN) {
            return;
        }
        if (!targetPartnerId.equals(principal.getPartnerId())) {
            throw new AccessDeniedException("You do not have permission to access another partner's data.");
        }
    }

    public Long resolveAuthorizedPartnerId(Long requestedPartnerId) {
        LogiFlowUserDetails principal = getCurrentPrincipal();
        if (principal.getRole() == UserRole.PLATFORM_ADMIN) {
            if (requestedPartnerId == null || requestedPartnerId <= 0) {
                throw new AccessDeniedException("Platform administrator must specify a valid partner ID.");
            }
            return requestedPartnerId;
        }

        Long ownPartnerId = principal.getPartnerId();
        if (requestedPartnerId != null && !requestedPartnerId.equals(ownPartnerId)) {
            throw new AccessDeniedException("You do not have permission to operate on another partner's data.");
        }
        return ownPartnerId;
    }

    private void validateRoleAndPartnerConsistency(LogiFlowUserDetails principal) {
        UserRole role = principal.getRole();
        Long partnerId = principal.getPartnerId();
        if (role == UserRole.PLATFORM_ADMIN && partnerId != null) {
            throw new AccessDeniedException("Invalid platform administrator tenant association.");
        }
        if ((role == UserRole.PARTNER_ADMIN || role == UserRole.PARTNER_USER)
            && (partnerId == null || partnerId <= 0)) {
            throw new AccessDeniedException("Partner user must have a valid partner association.");
        }
    }
}
