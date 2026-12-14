# LogiFlow – Database Design

> **Note:** This document describes the conceptual relational database design for **MySQL 8**. SQL migration scripts (e.g., Flyway) will be created during the implementation stages.

---

## 1. Design Principles

- **Partner-Level Isolation:** Partner-owned operational tables carry a `partner_id` foreign key so queries and access checks always scope data cleanly per partner.
- **Per-Partner Shipment Uniqueness:** A `shipment_id` must be unique *within a partner* (`UNIQUE (partner_id, shipment_id)`), rather than globally, because two different partners may use overlapping internal shipment identifiers.
- **Auditability & Traceability:** Every uploaded file, validation failure, and processing step is linked back to its `upload_job_id`.
- **Relational Integrity:** Foreign keys and `NOT NULL` constraints enforce valid relationships at the database layer.
- **Batch Compatibility:** In addition to LogiFlow's domain tables below, Spring Batch will manage its own `BATCH_*` metadata tables in MySQL 8 to track chunk checkpoints and restarts.

---

## 2. Entity Relationship Diagram

```mermaid
erDiagram
    partners ||--o{ users : "employs / scopes"
    partners ||--o{ partner_mappings : "defines"
    partners ||--o{ validation_rules : "configures (optional)"
    partners ||--o{ upload_jobs : "submits"
    partners ||--o{ shipments : "owns"

    users ||--o{ upload_jobs : "uploads"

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

    partner_mappings {
        BIGINT id PK
        BIGINT partner_id FK
        VARCHAR source_column
        VARCHAR target_field
        BOOLEAN required
        VARCHAR transform_hint
    }

    validation_rules {
        BIGINT id PK
        BIGINT partner_id FK
        VARCHAR target_field
        VARCHAR rule_type
        VARCHAR rule_value
        VARCHAR error_message
        BOOLEAN active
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

---

## 3. Table Descriptions

### 3.1 `partners`
Represents an external logistics partner (carrier, warehouse, or freight forwarder) onboarded onto LogiFlow.

- **Purpose:** Acts as the top-level tenant boundary for isolating data.
- **Key Fields:**
  - `id` (PK)
  - `partner_code` (Unique business identifier, e.g., `DHL_EU`, `ACME_FREIGHT`)
  - `name`, `contact_email`, `status` (`ACTIVE`, `SUSPENDED`)
  - `created_at`, `updated_at`
- **Relationships:** Parent to `users`, `partner_mappings`, `validation_rules`, `upload_jobs`, and `shipments`.

---

### 3.2 `users`
Stores user accounts for platform administrators, internal operations users, and external partner users.

- **Purpose:** Supports authentication (email + BCrypt password hash) and role-based access control.
- **Key Fields:**
  - `id` (PK)
  - `partner_id` (Nullable FK -> `partners.id`; `NULL` for platform-wide internal admins, required for `PARTNER_USER`)
  - `email` (Unique)
  - `password_hash`, `full_name`, `role` (`ADMIN`, `OPS_USER`, `PARTNER_USER`), `active`
  - `created_at`, `updated_at`
- **Relationships:**
  - Many-to-one with `partners` (for partner-scoped accounts).
  - One-to-many with `upload_jobs` (`uploaded_by_user_id`).

---

### 3.3 `partner_mappings`
Defines how a specific partner's CSV column headers translate into LogiFlow's standardized shipment fields.

- **Purpose:** Avoids forcing every partner to rename their existing ERP/WMS export headers before uploading.
- **Key Fields:**
  - `id` (PK)
  - `partner_id` (FK -> `partners.id`)
  - `source_column` (Exact header name in the partner's CSV, e.g., `AWB_NO`)
  - `target_field` (Canonical field in LogiFlow, e.g., `shipment_id`)
  - `required` (Boolean), `transform_hint` (e.g., date pattern `yyyy-MM-dd` or `dd/MM/yyyy`)
  - `created_at`, `updated_at`
- **Constraints:** Unique `(partner_id, source_column)` and unique `(partner_id, target_field)` so mappings remain unambiguous per partner.

---

### 3.4 `validation_rules`
Stores configurable validation checks applied to shipment records during batch processing.

- **Purpose:** Keeps validation rules transparent and maintainable without hardcoding every partner nuance into Java classes.
- **Key Fields:**
  - `id` (PK)
  - `partner_id` (Nullable FK -> `partners.id`; `NULL` indicates a global default rule, non-null indicates a partner-specific override/rule)
  - `target_field` (e.g., `shipment_id`, `weight`, `origin`)
  - `rule_type` (e.g., `REQUIRED`, `REGEX`, `MIN_VALUE`, `MAX_VALUE`, `ALLOWED_VALUES`, `DATE_FORMAT`)
  - `rule_value` (Parameter for the rule, e.g., `0.01` or `^[A-Z0-9-]+$`)
  - `error_message` (Human-readable message shown to users when the rule fails)
  - `active` (Boolean)
- **Relationships:** Optional many-to-one with `partners`.

---

### 3.5 `upload_jobs`
Tracks every CSV file upload from submission through batch completion or failure.

- **Purpose:** Connects an uploaded CSV file to its processing status, record counts, and completion timestamp.
- **Key Fields:**
  - `id` (PK)
  - `partner_id` (FK -> `partners.id`)
  - `original_filename`
  - `file_status` (`QUEUED`, `PROCESSING`, `COMPLETED`, `COMPLETED_WITH_ERRORS`, `FAILED`)
  - `total_records`, `valid_records`, `rejected_records`, `duplicate_records`
  - `created_at`, `completed_at`
- **Relationships:**
  - Belongs to `partners`.
  - Parent to `shipments`, `validation_errors`, and `processing_logs`.
- **Indexes:** Index on `(partner_id, file_status, created_at)` for fast dashboard queries.
- *(Note: S3 object key, checksum, and uploader reference columns can be added via future Flyway migrations in Stage 4.)*

---

### 3.6 `shipments`
Stores clean, validated shipment records ingested from partner CSV files.

- **Purpose:** Serves as the trusted operational dataset for logistics reporting and downstream consumption.
- **Key Fields:**
  - `id` (PK)
  - `partner_id` (FK -> `partners.id`)
  - `upload_job_id` (FK -> `upload_jobs.id`, records which job created the shipment)
  - `shipment_id` (Partner's shipment identifier)
  - `origin`, `destination`
  - `weight` (`DECIMAL(10, 3)`), `shipment_date` (`DATE`), `status` (`CREATED`, `IN_TRANSIT`, `DELIVERED`, etc.)
  - `created_at`, `updated_at`
- **Critical Constraint:**
  - `UNIQUE (partner_id, shipment_id)` — enforces shipment uniqueness **per partner** at the database level, preventing duplicate ingestion even under concurrent retries.

---

### 3.7 `validation_errors`
Stores every CSV row that failed validation or duplicate detection during a batch job.

- **Purpose:** Gives operations teams and partners exact, actionable feedback without failing valid rows in the same file.
- **Key Fields:**
  - `id` (PK)
  - `upload_job_id` (FK -> `upload_jobs.id`)
  - `row_number` (1-based CSV row index so users can locate the row in their spreadsheet)
  - `shipment_id` (Nullable; captured when present in the row)
  - `error_reason` (Plain-English explanation of the validation or duplicate error)
  - `created_at`
- **Indexes:** Index on `(upload_job_id, row_number)` for paginated error tables in the UI.

---

### 3.8 `processing_logs`
Records chronological lifecycle events and operational diagnostics for each upload job.

- **Purpose:** Provides an audit trail of what happened during upload, validation, batch chunk execution, retries, and failures.
- **Key Fields:**
  - `id` (PK)
  - `upload_job_id` (FK -> `upload_jobs.id`)
  - `log_level` (`INFO`, `WARN`, `ERROR`)
  - `message` (Detailed event description)
  - `created_at`
- **Relationships:** Many-to-one with `upload_jobs`.
