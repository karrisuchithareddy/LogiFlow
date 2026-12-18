package com.logiflow.repository;

import com.logiflow.dto.UploadJobAggregateProjection;
import com.logiflow.dto.UploadJobSummaryResponse;
import com.logiflow.entity.UploadJob;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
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

    @Query("""
        SELECT new com.logiflow.dto.UploadJobSummaryResponse(
            j.id,
            j.partner.id,
            j.originalFilename,
            j.fileStatus,
            j.totalRecords,
            j.validRecords,
            j.rejectedRecords,
            j.duplicateRecords,
            j.createdAt,
            j.completedAt
        )
        FROM UploadJob j
        WHERE j.partner.id = :partnerId
        ORDER BY j.createdAt DESC, j.id DESC
        """)
    List<UploadJobSummaryResponse> findSummariesByPartnerId(
        @Param("partnerId") Long partnerId,
        Pageable pageable
    );

    @Query("""
        SELECT new com.logiflow.dto.UploadJobSummaryResponse(
            j.id,
            j.partner.id,
            j.originalFilename,
            j.fileStatus,
            j.totalRecords,
            j.validRecords,
            j.rejectedRecords,
            j.duplicateRecords,
            j.createdAt,
            j.completedAt
        )
        FROM UploadJob j
        WHERE j.id = :id AND j.partner.id = :partnerId
        """)
    Optional<UploadJobSummaryResponse> findSummaryByIdAndPartnerId(
        @Param("id") Long id,
        @Param("partnerId") Long partnerId
    );

    @Query("""
        SELECT new com.logiflow.dto.UploadJobAggregateProjection(
            COUNT(j),
            COALESCE(SUM(CASE WHEN j.fileStatus = com.logiflow.entity.FileStatus.COMPLETED THEN 1L ELSE 0L END), 0L),
            COALESCE(SUM(CASE WHEN j.fileStatus = com.logiflow.entity.FileStatus.COMPLETED_WITH_ERRORS THEN 1L ELSE 0L END), 0L),
            COALESCE(SUM(CASE WHEN j.fileStatus = com.logiflow.entity.FileStatus.FAILED THEN 1L ELSE 0L END), 0L),
            COALESCE(SUM(j.rejectedRecords), 0L)
        )
        FROM UploadJob j
        WHERE j.partner.id = :partnerId
        """)
    UploadJobAggregateProjection aggregateUploadJobMetricsForPartner(@Param("partnerId") Long partnerId);
}
