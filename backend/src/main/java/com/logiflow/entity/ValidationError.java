package com.logiflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "validation_errors")
public class ValidationError {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_job_id", nullable = false, foreignKey = @ForeignKey(name = "fk_validation_errors_upload_job"))
    private UploadJob uploadJob;

    @Column(name = "`row_number`", nullable = false)
    private Integer rowNumber;

    @Column(name = "shipment_id", length = 100)
    private String shipmentId;

    @Column(name = "error_reason", nullable = false, length = 500)
    private String errorReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public ValidationError() {
    }

    public ValidationError(UploadJob uploadJob, Integer rowNumber, String shipmentId, String errorReason) {
        this.uploadJob = uploadJob;
        this.rowNumber = rowNumber;
        this.shipmentId = shipmentId;
        this.errorReason = errorReason;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public UploadJob getUploadJob() {
        return uploadJob;
    }

    public void setUploadJob(UploadJob uploadJob) {
        this.uploadJob = uploadJob;
    }

    public Integer getRowNumber() {
        return rowNumber;
    }

    public void setRowNumber(Integer rowNumber) {
        this.rowNumber = rowNumber;
    }

    public String getShipmentId() {
        return shipmentId;
    }

    public void setShipmentId(String shipmentId) {
        this.shipmentId = shipmentId;
    }

    public String getErrorReason() {
        return errorReason;
    }

    public void setErrorReason(String errorReason) {
        this.errorReason = errorReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
