package com.logiflow.repository;

import com.logiflow.entity.Partner;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PartnerRepository extends JpaRepository<Partner, Long> {

    Optional<Partner> findByPartnerCode(String partnerCode);

    boolean existsByPartnerCode(String partnerCode);
}
