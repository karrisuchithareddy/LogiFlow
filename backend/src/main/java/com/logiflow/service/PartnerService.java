package com.logiflow.service;

import com.logiflow.dto.CreatePartnerRequest;
import com.logiflow.dto.PartnerResponse;
import com.logiflow.entity.Partner;
import com.logiflow.exception.DuplicateResourceException;
import com.logiflow.exception.ResourceNotFoundException;
import com.logiflow.repository.PartnerRepository;
import com.logiflow.security.TenantAuthorizationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PartnerService {

    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;

    private final PartnerRepository partnerRepository;
    private final PartnerCodeGenerator partnerCodeGenerator;
    private final TenantAuthorizationService tenantAuthorizationService;

    public PartnerService(
        PartnerRepository partnerRepository,
        PartnerCodeGenerator partnerCodeGenerator,
        TenantAuthorizationService tenantAuthorizationService
    ) {
        this.partnerRepository = partnerRepository;
        this.partnerCodeGenerator = partnerCodeGenerator;
        this.tenantAuthorizationService = tenantAuthorizationService;
    }

    @Transactional
    public PartnerResponse createPartner(CreatePartnerRequest request) {
        tenantAuthorizationService.requirePlatformAdmin();

        String normalizedName = request.name().trim();
        String normalizedEmail = request.contactEmail().trim().toLowerCase();
        String partnerCode = generateUniquePartnerCode(normalizedName);

        Partner partner = new Partner(normalizedName, partnerCode, normalizedEmail);
        try {
            Partner saved = partnerRepository.save(partner);
            return PartnerResponse.fromEntity(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Partner code already exists.");
        }
    }

    @Transactional(readOnly = true)
    public List<PartnerResponse> listPartners() {
        tenantAuthorizationService.requirePlatformAdmin();

        return partnerRepository.findAllByOrderByCreatedAtDesc()
            .stream()
            .map(PartnerResponse::fromEntity)
            .toList();
    }

    @Transactional(readOnly = true)
    public PartnerResponse getPartnerById(Long id) {
        tenantAuthorizationService.requirePartnerAccess(id);

        Partner partner = partnerRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Partner not found."));
        return PartnerResponse.fromEntity(partner);
    }

    private String generateUniquePartnerCode(String partnerName) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String candidate = partnerCodeGenerator.generate(partnerName);
            if (!partnerRepository.existsByPartnerCode(candidate)) {
                return candidate;
            }
        }
        throw new DuplicateResourceException("Unable to allocate a unique partner code.");
    }
}
