package com.logiflow.service;

import com.logiflow.dto.AuthenticatedUserResponse;
import com.logiflow.dto.LoginRequest;
import com.logiflow.dto.LoginResponse;
import com.logiflow.security.JwtService;
import com.logiflow.security.LogiFlowUserDetails;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final String TOKEN_TYPE_BEARER = "Bearer";

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    public AuthService(AuthenticationManager authenticationManager, JwtService jwtService) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
    }

    public LoginResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.email().trim(), request.password())
        );

        if (!(authentication.getPrincipal() instanceof LogiFlowUserDetails userDetails)) {
            throw new BadCredentialsException("Authentication failed.");
        }

        String accessToken = jwtService.generateToken(
            userDetails.getId(),
            userDetails.getEmail(),
            userDetails.getRole(),
            userDetails.getPartnerId()
        );

        return new LoginResponse(
            accessToken,
            TOKEN_TYPE_BEARER,
            jwtService.getExpirationMs() / 1000L,
            toUserResponse(userDetails)
        );
    }

    public AuthenticatedUserResponse getCurrentUser(LogiFlowUserDetails userDetails) {
        if (userDetails == null) {
            throw new BadCredentialsException("Authentication is required.");
        }
        return toUserResponse(userDetails);
    }

    private AuthenticatedUserResponse toUserResponse(LogiFlowUserDetails userDetails) {
        return new AuthenticatedUserResponse(
            userDetails.getId(),
            userDetails.getEmail(),
            userDetails.getRole(),
            userDetails.getPartnerId()
        );
    }
}
