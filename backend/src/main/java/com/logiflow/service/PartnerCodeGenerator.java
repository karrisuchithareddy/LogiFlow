package com.logiflow.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Locale;

@Component
public class PartnerCodeGenerator {

    private static final String ALPHANUMERIC = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int PREFIX_MAX_LENGTH = 40;
    private static final int SUFFIX_LENGTH = 6;

    private final SecureRandom secureRandom = new SecureRandom();

    public String generate(String partnerName) {
        String normalized = normalizePrefix(partnerName);
        StringBuilder code = new StringBuilder(normalized.length() + 1 + SUFFIX_LENGTH);
        code.append(normalized).append('_');
        for (int i = 0; i < SUFFIX_LENGTH; i++) {
            code.append(ALPHANUMERIC.charAt(secureRandom.nextInt(ALPHANUMERIC.length())));
        }
        return code.toString();
    }

    private String normalizePrefix(String partnerName) {
        if (partnerName == null || partnerName.isBlank()) {
            return "PARTNER";
        }
        String upper = partnerName.trim().toUpperCase(Locale.ROOT);
        String replaced = upper.replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (replaced.isEmpty()) {
            return "PARTNER";
        }
        if (replaced.length() > PREFIX_MAX_LENGTH) {
            replaced = replaced.substring(0, PREFIX_MAX_LENGTH).replaceAll("_+$", "");
            if (replaced.isEmpty()) {
                return "PARTNER";
            }
        }
        return replaced;
    }
}
