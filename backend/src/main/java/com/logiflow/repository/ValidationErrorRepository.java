package com.logiflow.repository;

import com.logiflow.dto.UploadRejectionResponse;
import com.logiflow.entity.ValidationError;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ValidationErrorRepository extends JpaRepository<ValidationError, Long> {

    List<ValidationError> findByUploadJobIdOrderByRowNumberAsc(Long uploadJobId);

    @Query("""
        SELECT new com.logiflow.dto.UploadRejectionResponse(
            e.id,
            e.uploadJob.id,
            e.rowNumber,
            e.shipmentId,
            e.errorReason,
            e.createdAt
        )
        FROM ValidationError e
        WHERE e.uploadJob.id = :uploadJobId
        ORDER BY e.rowNumber ASC, e.id ASC
        """)
    List<UploadRejectionResponse> findRejectionsByUploadJobId(@Param("uploadJobId") Long uploadJobId);
}
