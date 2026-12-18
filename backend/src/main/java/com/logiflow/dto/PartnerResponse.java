package com.logiflow.dto;

import com.logiflow.entity.Partner;

import java.time.Instant;

public record PartnerResponse(
    Long id,
    String name,
    String partnerCode,
    String contactEmail,
    Boolean active,
    Instant createdAt,
    Instant updatedAt
) {
    public static PartnerResponse fromEntity(Partner partner) {
        return new PartnerResponse(
            partner.getId(),
            partner.getName(),
            partner.getPartnerCode(),
            partner.getContactEmail(),
            partner.getActive(),
            partner.getCreatedAt(),
            partner.getUpdatedAt()
        );
    }
}
