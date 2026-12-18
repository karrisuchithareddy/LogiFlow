# LogiFlow – Development Roadmap

This roadmap tracks LogiFlow's incremental development stages. Only completed and verified capabilities are marked complete; upcoming stages remain pending.

---

## Stage 1: Project Initialization & Architecture Planning *(Completed)*

- Inspect local environment (Java 21, Maven, Node.js, npm, Git).
- Initialize `D:\LogiFlow` repository structure (`backend/`, `frontend/`, `docs/`), Git repository, and `.gitignore`.
- Author foundational architecture, database, overview, and roadmap documentation.

---

## Stage 2: Backend Foundation & Database Setup *(Completed)*

- Initialize Spring Boot 3.4.3 Maven backend (`com.logiflow`) with Java 21.
- Configure MySQL 8 (`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`) and Flyway `V1__create_initial_schema.sql` for the 6 core tables (`partners`, `users`, `upload_jobs`, `shipments` with `UNIQUE (partner_id, shipment_id)`, `validation_errors`, `processing_logs`).
- Implement JPA entities & repositories with `spring.jpa.hibernate.ddl-auto=validate`, UTC `Clock`, `GET /api/health`, Actuator `/actuator/health`, and `GlobalExceptionHandler`.
- Verify Flyway V1 migration, all 6 tables, and Hibernate schema validation against live MySQL 8 via `LogiFlowMySqlIntegrationTest`.

---

## Stage 3: Security, Authentication, Partner Management & Tenant Isolation *(Completed)*

- **Checkpoint 1:** Added Spring Security and JJWT (`0.12.6`), `UserRole` (`PLATFORM_ADMIN`, `PARTNER_ADMIN`, `PARTNER_USER`), `PasswordConfig` (`BCryptPasswordEncoder`), `JwtProperties`, and `JwtService` (HS256, >= 32-byte `JWT_SECRET`, strict expiration and claims checks).
- **Checkpoint 2:** Implemented `LogiFlowUserDetails`, `CustomUserDetailsService`, `JwtAuthenticationFilter` (with DB active-user verification), stateless `SecurityConfig`, `RestAuthenticationEntryPoint` (`401`), `RestAccessDeniedHandler` (`403`), `AuthService`, and `AuthController` (`POST /api/auth/login`, `GET /api/auth/me`).
- **Checkpoint 3:** Implemented environment-based idempotent `PLATFORM_ADMIN` bootstrap (`PlatformAdminBootstrapService`, `PlatformAdminBootstrapRunner`), `TenantAuthorizationService` for service-layer tenant isolation, `PartnerCodeGenerator`, `PartnerService`, and `PartnerController` (`POST /api/partners`, `GET /api/partners`, `GET /api/partners/{id}`).
- **Checkpoint 4:** Updated `README.md` and `docs/` (`PROJECT_OVERVIEW.md`, `SYSTEM_ARCHITECTURE.md`, `DATABASE_DESIGN.md`, `DEVELOPMENT_ROADMAP.md`), and created `docs/API_DOCUMENTATION.md` and `docs/ROLE_PERMISSION_MATRIX.md`.

---

## Stage 4: CSV Upload & Optional AWS S3 Integration *(Pending)*

- Implement CSV upload endpoint (`POST /api/uploads`) and upload job query APIs (`GET /api/uploads`, `GET /api/uploads/{jobId}`) with `TenantAuthorizationService` isolation.
- Optional AWS S3 integration for private raw CSV archival using environment-injected credentials.
- Add partner user management endpoints (`PLATFORM_ADMIN` / `PARTNER_ADMIN` workflows) if needed ahead of partner CSV testing.

---

## Stage 5: CSV Parsing, Shipment Validation & Duplicate Detection *(Pending)*

- Implement streaming CSV parsing (Apache Commons CSV) and batch processing (Spring Batch).
- Implement shipment field validation (and configurable `partner_mappings` / `validation_rules` as needed).
- Implement per-partner duplicate detection (`(partner_id, shipment_id)`).
- Persist valid rows to `shipments`, failed rows to `validation_errors`, and job lifecycle events to `processing_logs`, with safe retry support.

---

## Stage 6: Reporting APIs & OpenAPI Documentation *(Pending)*

- Implement partner-isolated query/reporting APIs for valid shipments, rejected-row reporting (`validation_errors`), and job `processing_logs`.
- Configure Swagger / OpenAPI (`springdoc-openapi`) with Bearer JWT documentation.

---

## Stage 7: Frontend Dashboard *(Pending)*

- Initialize React + TypeScript + Vite + Tailwind CSS app inside `frontend/`.
- Implement login UI, authenticated route guards, partner management view, CSV upload page, job status & rejected-row error inspector, and shipment dashboard.

---

## Stage 8: End-to-End Testing & Hardening *(Pending)*

- Add end-to-end integration tests (Testcontainers + MySQL 8) covering CSV upload, shipment validation, duplicate detection, error reporting, and retry behavior.
- Complete frontend verification and security/release review.

---

## Optional / Post-v1 Backlog *(Pending / Optional)*

- **Optional ML Anomaly Detection:** Flag unusual shipment weights, routes, or volume spikes after deterministic rule validation stabilizes.
