package com.logiflow.security;

import com.logiflow.entity.User;
import com.logiflow.entity.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

public class LogiFlowUserDetails implements UserDetails {

    private final Long id;
    private final String email;
    private final String passwordHash;
    private final UserRole role;
    private final Long partnerId;
    private final boolean active;
    private final List<GrantedAuthority> authorities;

    public LogiFlowUserDetails(
        Long id,
        String email,
        String passwordHash,
        UserRole role,
        Long partnerId,
        boolean active
    ) {
        if (role == null) {
            throw new IllegalArgumentException("role must not be null.");
        }
        if (role == UserRole.PLATFORM_ADMIN && partnerId != null) {
            throw new IllegalStateException("PLATFORM_ADMIN must not be associated with a partner.");
        }
        if ((role == UserRole.PARTNER_ADMIN || role == UserRole.PARTNER_USER) && partnerId == null) {
            throw new IllegalStateException(role + " must be associated with a partner.");
        }
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.partnerId = partnerId;
        this.active = active;
        this.authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    public static LogiFlowUserDetails fromUser(User user) {
        Long partnerId = user.getPartner() != null ? user.getPartner().getId() : null;
        return new LogiFlowUserDetails(
            user.getId(),
            user.getEmail(),
            user.getPasswordHash(),
            user.getRole(),
            partnerId,
            Boolean.TRUE.equals(user.getActive())
        );
    }

    public static LogiFlowUserDetails fromClaims(JwtClaims claims) {
        return new LogiFlowUserDetails(
            claims.userId(),
            claims.email(),
            null,
            claims.role(),
            claims.partnerId(),
            true
        );
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public UserRole getRole() {
        return role;
    }

    public Long getPartnerId() {
        return partnerId;
    }

    public boolean isActive() {
        return active;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    @Override
    public String toString() {
        return "LogiFlowUserDetails{id=" + id + ", email='" + email + "', role=" + role
            + ", partnerId=" + partnerId + ", active=" + active + '}';
    }
}
