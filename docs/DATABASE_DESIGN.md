# LogiFlow – Database Design

This document reflects the **MySQL 8** schema implemented in [V1__create_initial_schema.sql](file:///D:/LogiFlow/backend/src/main/resources/db/migration/V1__create_initial_schema.sql) and mapped by the JPA entities in `com.logiflow.entity`.

---

## 1. Design Principles

- **Schema Ownership:** Flyway manages schema migrations (`V1__create_initial_schema.sql`); Hibernate verifies entity mappings via `spring.jpa.hibernate.ddl-auto=validate`.
- **Storage & Charset:** All tables use `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci` and `TIMESTAMP(6)` UTC timestamps.
- **Partner-Level Isolation:** Partner-owned operational tables carry a `partner_id` foreign key.
- **Per-Partner Shipment Uniqueness:** `shipments` enforces `UNIQUE (partner_id, shipment_id)` so two different partners can use identical shipment IDs without colliding, while duplicates within the same partner are prevented.

---

## 2. Existing Core Tables (Flyway V1 – Implemented)

```mermaid
erDiagram
    partners ||--o{ users : "scopes (nullable)"
    partners ||--o{ upload_jobs : "submits"
    partners ||--o{ shipments : "owns"

    upload_jobs ||--o{ shipments : "produces"
    upload_jobs ||--o{ validation_errors : "records"
    upload_jobs ||--o{ processing_logs : "emits"

    partners {
        BIGINT id PK
        VARCHAR name
        VARCHAR partner_code UK
        VARCHAR contact_email
        BOOLEAN active
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    users {
        BIGINT id PK
        VARCHAR full_name
        VARCHAR email UK
        VARCHAR password_hash
        VARCHAR role
        BIGINT partner_id FK
        BOOLEAN active
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    upload_jobs {
        BIGINT id PK
        BIGINT partner_id FK
        VARCHAR original_filename
        VARCHAR file_status
        INT total_records
        INT valid_records
        INT rejected_records
        INT duplicate_records
        TIMESTAMP created_at
        TIMESTAMP completed_at
    }

    shipments {
        BIGINT id PK
        BIGINT partner_id FK
        BIGINT upload_job_id FK
        VARCHAR shipment_id
        VARCHAR origin
        VARCHAR destination
        DECIMAL weight
        DATE shipment_date
        VARCHAR status
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    validation_errors {
        BIGINT id PK
        BIGINT upload_job_id FK
        INT row_number
        VARCHAR shipment_id
        VARCHAR error_reason
        TIMESTAMP created_at
    }

    processing_logs {
        BIGINT id PK
        BIGINT upload_job_id FK
        VARCHAR log_level
        TEXT message
        TIMESTAMP created_at
    }
```

### 2.1 `partners` (`Partner.java`)
Represents an onboarded logistics partner and top-level tenant boundary.
- **Columns:** `id` (PK), `name` (`VARCHAR(150)`), `partner_code` (`VARCHAR(64)`, unique `uk_partners_partner_code`), `contact_email` (`VARCHAR(255)`), `active` (`BOOLEAN`, default `TRUE`), `created_at`, `updated_at`.
- **Relationships:** Referenced by `users`, `upload_jobs`, and `shipments` (`ON DELETE RESTRICT`).

### 2.2 `users` (`User.java`)
Stores platform administrators and partner-scoped user accounts.
- **Columns:** `id` (PK), `full_name` (`VARCHAR(150)`), `email` (`VARCHAR(255)`, unique `uk_users_email`), `password_hash` (`VARCHAR(255)`, BCrypt), `role` (`VARCHAR(50)` — `PLATFORM_ADMIN`, `PARTNER_ADMIN`, `PARTNER_USER`), `partner_id` (nullable FK `fk_users_partner` -> `partners.id`), `active` (`BOOLEAN`, default `TRUE`), `created_at`, `updated_at`.
- **Indexes:** `idx_users_partner_id`, `idx_users_role`.
- **Notes:** `partner_id` is `NULL` for `PLATFORM_ADMIN` and required by application security logic for `PARTNER_ADMIN` and `PARTNER_USER`.

### 2.3 `upload_jobs` (`UploadJob.java`)
Tracks CSV upload job status and aggregate record counters (used by upcoming Stage 4–5 ingestion).
- **Columns:** `id` (PK), `partner_id` (FK `fk_upload_jobs_partner` -> `partners.id`), `original_filename` (`VARCHAR(255)`), `file_status` (`VARCHAR(50)` — `QUEUED`, `PROCESSING`, `COMPLETED`, `COMPLETED_WITH_ERRORS`, `FAILED`), `total_records`, `valid_records`, `rejected_records`, `duplicate_records`, `created_at`, `completed_at` (nullable).
- **Indexes:** `idx_upload_jobs_partner_status_created`, `idx_upload_jobs_created_at`.

### 2.4 `shipments` (`Shipment.java`)
Stores validated shipment records ingested from partner uploads (used by upcoming Stage 5–6 features).
- **Columns:** `id` (PK), `partner_id` (FK `fk_shipments_partner`), `upload_job_id` (FK `fk_shipments_upload_job`), `shipment_id` (`VARCHAR(100)`), `origin` (`VARCHAR(120)`), `destination` (`VARCHAR(120)`), `weight` (`DECIMAL(12, 3)`), `shipment_date` (`DATE`), `status` (`VARCHAR(50)` — `CREATED`, `IN_TRANSIT`, `DELIVERED`, `CANCELLED`), `created_at`, `updated_at`.
- **Unique Constraint:** `uk_shipments_partner_shipment_id` on `(partner_id, shipment_id)`.
- **Indexes:** `idx_shipments_upload_job_id`, `idx_shipments_partner_status`.

### 2.5 `validation_errors` (`ValidationError.java`)
Stores row-level validation/duplicate failures linked to an upload job.
- **Columns:** `id` (PK), `upload_job_id` (FK `fk_validation_errors_upload_job` with `ON DELETE CASCADE`), `` `row_number` `` (`INT`, quoted for MySQL 8 compatibility), `shipment_id` (`VARCHAR(100)`, nullable), `error_reason` (`VARCHAR(500)`), `created_at`.
- **Index:** `idx_validation_errors_job_row` on `(upload_job_id, `row_number`)`.

### 2.6 `processing_logs` (`ProcessingLog.java`)
Stores chronological operational log events for each upload job.
- **Columns:** `id` (PK), `upload_job_id` (FK `fk_processing_logs_upload_job` with `ON DELETE CASCADE`), `log_level` (`VARCHAR(20)` — `INFO`, `WARN`, `ERROR`), `message` (`TEXT`), `created_at`.
- **Index:** `idx_processing_logs_job_created` on `(upload_job_id, created_at)`.

---

## 3. Planned Future Tables (Not Yet Migrated)

As CSV processing and partner configuration are implemented in future stages, additional Flyway migrations (`V2+`) may introduce:
- `partner_mappings` — partner-specific CSV column header mappings.
- `validation_rules` — configurable field validation rules.
- Spring Batch metadata tables (`BATCH_*`) and optional S3 object metadata columns on `upload_jobs`.
