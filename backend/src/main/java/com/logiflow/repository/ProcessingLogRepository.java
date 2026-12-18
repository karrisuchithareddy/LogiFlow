package com.logiflow.repository;

import com.logiflow.dto.ProcessingLogEntryResponse;
import com.logiflow.entity.ProcessingLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProcessingLogRepository extends JpaRepository<ProcessingLog, Long> {

    List<ProcessingLog> findByUploadJobIdOrderByCreatedAtAsc(Long uploadJobId);

    @Query("""
        SELECT new com.logiflow.dto.ProcessingLogEntryResponse(
            l.id,
            l.logLevel,
            l.message,
            l.createdAt
        )
        FROM ProcessingLog l
        WHERE l.uploadJob.id = :uploadJobId
        ORDER BY l.createdAt ASC, l.id ASC
        """)
    List<ProcessingLogEntryResponse> findEntriesByUploadJobId(@Param("uploadJobId") Long uploadJobId);
}
