package com.logiflow.security;

import com.logiflow.entity.User;
import com.logiflow.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException("User email must not be blank.");
        }
        User user = userRepository.findByEmailIgnoreCase(username.trim())
            .orElseThrow(() -> new UsernameNotFoundException("User not found."));
        return LogiFlowUserDetails.fromUser(user);
    }

    @Transactional(readOnly = true)
    public boolean isActiveUser(Long userId) {
        return userId != null && userRepository.existsByIdAndActiveTrue(userId);
    }
}
