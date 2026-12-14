package com.logiflow.repository;

import com.logiflow.entity.UploadJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UploadJobRepository extends JpaRepository<UploadJob, Long> {

    List<UploadJob> findByPartnerIdOrderByCreatedAtDesc(Long partnerId);
}
