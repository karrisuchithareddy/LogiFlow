package com.logiflow.repository;

import com.logiflow.entity.UploadJob;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UploadJobRepository extends JpaRepository<UploadJob, Long> {

    List<UploadJob> findByPartnerIdOrderByCreatedAtDesc(Long partnerId);

    @EntityGraph(attributePaths = "partner")
    Optional<UploadJob> findWithPartnerById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "partner")
    @Query("SELECT j FROM UploadJob j WHERE j.id = :id")
    Optional<UploadJob> findWithPartnerByIdForUpdate(@Param("id") Long id);
}
