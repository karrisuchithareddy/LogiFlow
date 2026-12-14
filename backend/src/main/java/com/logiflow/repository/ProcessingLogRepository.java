package com.logiflow.repository;

import com.logiflow.entity.ProcessingLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProcessingLogRepository extends JpaRepository<ProcessingLog, Long> {

    List<ProcessingLog> findByUploadJobIdOrderByCreatedAtAsc(Long uploadJobId);
}
