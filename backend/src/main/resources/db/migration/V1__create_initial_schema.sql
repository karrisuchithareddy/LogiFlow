-- LogiFlow Initial Schema (MySQL 8)
-- Owned and executed by Flyway. Hibernate validates against this schema (ddl-auto=validate).

CREATE TABLE partners (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(150) NOT NULL,
    partner_code VARCHAR(64) NOT NULL,
    contact_email VARCHAR(255) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_partners PRIMARY KEY (id),
    CONSTRAINT uk_partners_partner_code UNIQUE (partner_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(50) NOT NULL,
    partner_id BIGINT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT fk_users_partner FOREIGN KEY (partner_id) REFERENCES partners (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_users_partner_id ON users (partner_id);
CREATE INDEX idx_users_role ON users (role);

CREATE TABLE upload_jobs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    partner_id BIGINT NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    file_status VARCHAR(50) NOT NULL,
    total_records INT NOT NULL DEFAULT 0,
    valid_records INT NOT NULL DEFAULT 0,
    rejected_records INT NOT NULL DEFAULT 0,
    duplicate_records INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at TIMESTAMP(6) NULL,
    CONSTRAINT pk_upload_jobs PRIMARY KEY (id),
    CONSTRAINT fk_upload_jobs_partner FOREIGN KEY (partner_id) REFERENCES partners (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_upload_jobs_partner_status_created ON upload_jobs (partner_id, file_status, created_at);
CREATE INDEX idx_upload_jobs_created_at ON upload_jobs (created_at);

CREATE TABLE shipments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    partner_id BIGINT NOT NULL,
    upload_job_id BIGINT NOT NULL,
    shipment_id VARCHAR(100) NOT NULL,
    origin VARCHAR(120) NOT NULL,
    destination VARCHAR(120) NOT NULL,
    weight DECIMAL(12, 3) NOT NULL,
    shipment_date DATE NOT NULL,
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_shipments PRIMARY KEY (id),
    CONSTRAINT uk_shipments_partner_shipment_id UNIQUE (partner_id, shipment_id),
    CONSTRAINT fk_shipments_partner FOREIGN KEY (partner_id) REFERENCES partners (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_shipments_upload_job FOREIGN KEY (upload_job_id) REFERENCES upload_jobs (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_shipments_upload_job_id ON shipments (upload_job_id);
CREATE INDEX idx_shipments_partner_status ON shipments (partner_id, status);

CREATE TABLE validation_errors (
    id BIGINT NOT NULL AUTO_INCREMENT,
    upload_job_id BIGINT NOT NULL,
    `row_number` INT NOT NULL,
    shipment_id VARCHAR(100) NULL,
    error_reason VARCHAR(500) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_validation_errors PRIMARY KEY (id),
    CONSTRAINT fk_validation_errors_upload_job FOREIGN KEY (upload_job_id) REFERENCES upload_jobs (id)
        ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_validation_errors_job_row ON validation_errors (upload_job_id, `row_number`);

CREATE TABLE processing_logs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    upload_job_id BIGINT NOT NULL,
    log_level VARCHAR(20) NOT NULL,
    message TEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_processing_logs PRIMARY KEY (id),
    CONSTRAINT fk_processing_logs_upload_job FOREIGN KEY (upload_job_id) REFERENCES upload_jobs (id)
        ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_processing_logs_job_created ON processing_logs (upload_job_id, created_at);
