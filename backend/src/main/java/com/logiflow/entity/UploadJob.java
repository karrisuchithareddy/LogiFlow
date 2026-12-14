package com.logiflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "upload_jobs")
public class UploadJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "partner_id", nullable = false, foreignKey = @ForeignKey(name = "fk_upload_jobs_partner"))
    private Partner partner;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "file_status", nullable = false, length = 50)
    private FileStatus fileStatus;

    @Column(name = "total_records", nullable = false)
    private Integer totalRecords = 0;

    @Column(name = "valid_records", nullable = false)
    private Integer validRecords = 0;

    @Column(name = "rejected_records", nullable = false)
    private Integer rejectedRecords = 0;

    @Column(name = "duplicate_records", nullable = false)
    private Integer duplicateRecords = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    public UploadJob() {
    }

    public UploadJob(Partner partner, String originalFilename, FileStatus fileStatus) {
        this.partner = partner;
        this.originalFilename = originalFilename;
        this.fileStatus = fileStatus;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
        if (this.totalRecords == null) {
            this.totalRecords = 0;
        }
        if (this.validRecords == null) {
            this.validRecords = 0;
        }
        if (this.rejectedRecords == null) {
            this.rejectedRecords = 0;
        }
        if (this.duplicateRecords == null) {
            this.duplicateRecords = 0;
        }
    }

    public Long getId() {
        return id;
    }

    public Partner getPartner() {
        return partner;
    }

    public void setPartner(Partner partner) {
        this.partner = partner;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public void setOriginalFilename(String originalFilename) {
        this.originalFilename = originalFilename;
    }

    public FileStatus getFileStatus() {
        return fileStatus;
    }

    public void setFileStatus(FileStatus fileStatus) {
        this.fileStatus = fileStatus;
    }

    public Integer getTotalRecords() {
        return totalRecords;
    }

    public void setTotalRecords(Integer totalRecords) {
        this.totalRecords = totalRecords;
    }

    public Integer getValidRecords() {
        return validRecords;
    }

    public void setValidRecords(Integer validRecords) {
        this.validRecords = validRecords;
    }

    public Integer getRejectedRecords() {
        return rejectedRecords;
    }

    public void setRejectedRecords(Integer rejectedRecords) {
        this.rejectedRecords = rejectedRecords;
    }

    public Integer getDuplicateRecords() {
        return duplicateRecords;
    }

    public void setDuplicateRecords(Integer duplicateRecords) {
        this.duplicateRecords = duplicateRecords;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }
}
