# LogiFlow – Logistics Data Quality & Automation Platform

> **Status: Under Development (Stages 1–3 Complete)**  
> Backend foundation, Flyway initial schema (`V1__create_initial_schema.sql`), stateless JWT authentication, `PLATFORM_ADMIN` bootstrap, partner management, and service-layer tenant isolation are implemented and tested. CSV upload/parsing, shipment validation, duplicate detection, reporting APIs, optional AWS S3 storage, and the React frontend are **not** implemented yet.

LogiFlow is a full-stack **modular monolith** platform designed to automate the ingestion, validation, deduplication, and reporting of shipment CSV files submitted by logistics partners, with strict partner-level tenant isolation.

---

## Implemented Features (Stages 1–3)

- **Spring Boot 3.4.3 Backend Foundation:** Layered modular monolith (`config`, `controller`, `dto`, `entity`, `exception`, `repository`, `security`, `service`) on Java 21 and Maven.
- **MySQL 8 & Flyway Schema (`V1__create_initial_schema.sql`):** Versioned creation of the 6 core tables (`partners`, `users`, `upload_jobs`, `shipments`, `validation_errors`, `processing_logs`) validated by Hibernate (`ddl-auto=validate`).
- **Health & Error Handling:** `GET /api/health`, Spring Boot Actuator `GET /actuator/health`, and centralized `@RestControllerAdvice` JSON error responses (`ApiErrorResponse`) with Bean Validation field errors.
- **Password Security & Authentication:** `BCryptPasswordEncoder`, custom `UserDetailsService` (`findByEmailIgnoreCase`), inactive-user rejection, `POST /api/auth/login`, and `GET /api/auth/me`.
- **Stateless JWT Security:** HS256 JWT issuance and validation (`JwtService`) using an environment-supplied secret (`JWT_SECRET`, >= 32 bytes), configurable expiration (`JWT_EXPIRATION_MS`), and `JwtAuthenticationFilter` active-user verification.
- **Initial `PLATFORM_ADMIN` Bootstrap:** Idempotent startup initialization via `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` without hardcoded credentials or public admin registration.
- **Partner Management & Tenant Isolation:** `POST /api/partners`, `GET /api/partners`, and `GET /api/partners/{id}` with backend-generated unique `partnerCode`, controller `@PreAuthorize` rules, and service-layer tenant isolation (`TenantAuthorizationService`).

---

## Planned Features (Pending Stages 4+)

- CSV upload and streaming parsing (Apache Commons CSV / Spring Batch)
- Optional private AWS S3 file storage
- Shipment validation rules and per-partner duplicate detection (`(partner_id, shipment_id)`)
- Rejected-row reporting and job processing log APIs
- Shipment reporting dashboard and React + TypeScript frontend
- Swagger / OpenAPI docs and Testcontainers integration hardening
- Optional ML anomaly detection (post-v1 / optional)

---

## Technology Stack

| Area | Technologies |
| --- | --- |
| **Backend (Implemented)** | Java 21, Spring Boot 3.4.3, Spring Web, Spring Data JPA, Spring Security, JJWT `0.12.6`, Spring Boot Validation, Spring Boot Actuator, Flyway (`flyway-core`, `flyway-mysql`), MySQL Connector/J, Maven, JUnit 5, Mockito |
| **Backend (Planned)** | Spring Batch, Apache Commons CSV, AWS S3 SDK (optional), Swagger / OpenAPI, Testcontainers |
| **Database** | MySQL 8 (`InnoDB`, `utf8mb4`) |
| **Frontend (Planned)** | React, TypeScript, Vite, Tailwind CSS |

---

## Prerequisites

- **Java:** JDK 21
- **Build Tool:** Apache Maven 3.9+
- **Database:** Running **MySQL 8** instance

---

## MySQL Database Setup & Migrations

1. Create the target database in MySQL 8 (if it does not already exist):
   ```sql
   CREATE DATABASE IF NOT EXISTS logiflow_db
     CHARACTER SET utf8mb4
     COLLATE utf8mb4_unicode_ci;
   ```
2. Grant access to your dedicated MySQL application user (e.g., `logiflow_user`).
3. **Flyway Ownership:** Flyway executes migrations from `backend/src/main/resources/db/migration/` automatically on startup (`V1__create_initial_schema.sql`).
4. **Hibernate Validation:** `spring.jpa.hibernate.ddl-auto=validate` verifies that all 6 JPA entities match the MySQL schema without modifying tables automatically.

---

## Backend Environment Variables

Do **not** commit real passwords, JWT secrets, or credentials. Configure these environment variables in your shell or local ignored `.env` (see [backend/.env.example](backend/.env.example)):

| Variable | Default | Required? | Description |
| --- | --- | --- | --- |
| `SERVER_PORT` | `8080` | Optional | HTTP port for the Spring Boot server |
| `DB_HOST` | `localhost` | Optional | MySQL server hostname |
| `DB_PORT` | `3306` | Optional | MySQL server port |
| `DB_NAME` | `logiflow_db` | Optional | Target MySQL database name |
| `DB_USERNAME` | *(empty)* | Required | MySQL username |
| `DB_PASSWORD` | *(empty)* | Required | MySQL password |
| `JWT_SECRET` | *(empty)* | Required | HS256 signing secret (**minimum 32 bytes**) |
| `JWT_EXPIRATION_MS` | `3600000` | Optional | Access token lifetime in milliseconds (default 1 hour) |
| `BOOTSTRAP_ADMIN_EMAIL` | *(empty)* | Optional | Initial `PLATFORM_ADMIN` email (bootstrap runs only if both email and password are set) |
| `BOOTSTRAP_ADMIN_PASSWORD` | *(empty)* | Optional | Initial `PLATFORM_ADMIN` password (>= 8 chars; hashed with BCrypt) |
| `BOOTSTRAP_ADMIN_NAME` | `Platform Administrator` | Optional | Display name for the initial `PLATFORM_ADMIN` |

> **Bootstrap Notes:** If both `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` are unset, bootstrap is skipped cleanly. If only one is provided, startup fails fast without exposing secrets. If a `PLATFORM_ADMIN` already exists, bootstrap skips without overwriting the existing administrator.

---

## How to Run the Backend

From `D:\LogiFlow\backend`:

1. Export the required environment variables (`DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, and optionally `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` on first run).
2. Start the Spring Boot application:
   ```powershell
   mvn spring-boot:run
   ```
3. Verify health endpoints:
   - `GET http://localhost:8080/api/health`
   - `GET http://localhost:8080/actuator/health`

---

## How to Run Tests

From `D:\LogiFlow\backend`:

- Run unit, security, and MockMvc tests (live MySQL integration tests are skipped if `DB_PASSWORD` is unset):
  ```powershell
  mvn clean test
  ```
- Run the full suite including live MySQL integration checks (`LogiFlowMySqlIntegrationTest`) with `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, and `DB_PASSWORD` set in your PowerShell session:
  ```powershell
  mvn clean verify
  ```

---

## Repository Structure

```text
LogiFlow/
├── backend/
│   ├── src/main/java/com/logiflow/
│   │   ├── config/           # SecurityConfig, PasswordConfig, TimeConfig, JwtProperties, BootstrapAdmin*
│   │   ├── controller/       # HealthController, AuthController, PartnerController
│   │   ├── dto/              # Request/response records & ApiErrorResponse
│   │   ├── entity/           # Partner, User, UploadJob, Shipment, ValidationError, ProcessingLog & enums
│   │   ├── exception/        # GlobalExceptionHandler & domain exceptions
│   │   ├── repository/       # Spring Data JPA repositories
│   │   ├── security/         # JwtService, JwtAuthenticationFilter, CustomUserDetailsService, TenantAuthorizationService, 401/403 handlers
│   │   ├── service/          # AuthService, PartnerService, PartnerCodeGenerator, PlatformAdminBootstrapService, HealthService
│   │   └── LogiFlowApplication.java
│   ├── src/main/resources/
│   │   ├── db/migration/V1__create_initial_schema.sql
│   │   └── application.yml
│   ├── src/test/java/com/logiflow/
│   ├── .env.example
│   └── pom.xml
├── frontend/                 # Planned for Stage 7
├── docs/
│   ├── PROJECT_OVERVIEW.md
│   ├── SYSTEM_ARCHITECTURE.md
│   ├── DATABASE_DESIGN.md
│   ├── API_DOCUMENTATION.md
│   ├── ROLE_PERMISSION_MATRIX.md
│   └── DEVELOPMENT_ROADMAP.md
├── .gitignore
└── README.md
```

---

## Documentation

- [Project Overview](docs/PROJECT_OVERVIEW.md) — Business problem, solution, user roles, v1 scope, and postponed features.
- [System Architecture](docs/SYSTEM_ARCHITECTURE.md) — Modular monolith design, authentication/JWT flow, tenant isolation, and planned pipeline.
- [Database Design](docs/DATABASE_DESIGN.md) — Existing V1 MySQL schema (`partners`, `users`, `upload_jobs`, `shipments`, `validation_errors`, `processing_logs`) and future planned tables.
- [API Documentation](docs/API_DOCUMENTATION.md) — Implemented endpoints, payloads, validation rules, and error format.
- [Role & Permission Matrix](docs/ROLE_PERMISSION_MATRIX.md) — Role definitions, endpoint access rules, and service-layer tenant isolation.
- [Development Roadmap](docs/DEVELOPMENT_ROADMAP.md) — Stage-by-stage progress across Stages 1–8.
