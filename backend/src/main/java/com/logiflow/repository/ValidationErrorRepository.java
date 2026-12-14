package com.logiflow.repository;

import com.logiflow.entity.ValidationError;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ValidationErrorRepository extends JpaRepository<ValidationError, Long> {

    List<ValidationError> findByUploadJobIdOrderByRowNumberAsc(Long uploadJobId);
}
