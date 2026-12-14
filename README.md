# LogiFlow – Logistics Data Quality & Automation Platform

> **Status: Under Development (Stage 2 – Backend Foundation & Database Schema Setup)**  
> The Spring Boot 3.x backend skeleton, Flyway initial schema (`V1__create_initial_schema.sql`), JPA entities/repositories, `/api/health` endpoint, and global exception handling are in place. Authentication/JWT, CSV processing, AWS S3 integration, and the React frontend are **not** implemented yet.

LogiFlow is a full-stack **modular monolith** platform designed to automate the ingestion, validation, deduplication, and reporting of shipment CSV files submitted by logistics partners.

---

## Main Capabilities (Planned)

- **Partner CSV Ingestion:** Upload shipment CSV files via a web dashboard and archive raw files privately in AWS S3.
- **Configurable Column Mapping:** Map partner-specific CSV headers into a canonical shipment schema (`partner_mappings`).
- **Batch Processing for Large Files:** Stream and process CSV files in chunks using Spring Batch and Apache Commons CSV.
- **Automated Validation & Error Tracking:** Detect missing/invalid fields using configurable rules and persist clear row-level error reasons (`validation_errors`).
- **Per-Partner Duplicate Prevention:** Enforce shipment uniqueness per partner (`(partner_id, shipment_id)`) and support safe retries.
- **Operational Dashboard:** Monitor upload job statuses, valid vs. rejected record counts, processing logs, and clean shipment records in a React + TypeScript UI.
- **Role-Based Security & Tenant Isolation:** Stateless JWT authentication with strict partner-level data isolation.

---

## Technology Stack

| Area | Technologies |
| --- | --- |
| **Backend (Implemented Foundation)** | Java 21, Spring Boot 3.4.3, Spring Web, Spring Data JPA, Spring Boot Validation, Spring Boot Actuator, Flyway (`flyway-core`, `flyway-mysql`), MySQL Connector/J, Maven, JUnit 5 |
| **Backend (Planned in Stages 3–6)** | Spring Security, JWT, Spring Batch, Apache Commons CSV, AWS S3 SDK, Swagger / OpenAPI, Testcontainers |
| **Database** | MySQL 8 (`InnoDB`, `utf8mb4`) |
| **Frontend (Planned in Stage 7)** | React, TypeScript, Vite, Tailwind CSS |

---

## Repository Structure

```text
LogiFlow/
├── backend/                  # Spring Boot 3.x modular monolith (Stage 2 foundation)
│   ├── src/main/java/com/logiflow/
│   │   ├── config/           # UTC clock configuration
│   │   ├── controller/       # REST endpoints (GET /api/health)
│   │   ├── dto/              # Response and API error DTOs
│   │   ├── entity/           # JPA entities & domain enums
│   │   ├── exception/        # Global @RestControllerAdvice error handler
│   │   ├── repository/       # Spring Data JPA repositories
│   │   ├── service/          # Service layer
│   │   └── LogiFlowApplication.java
│   ├── src/main/resources/
│   │   ├── db/migration/V1__create_initial_schema.sql
│   │   └── application.yml
│   ├── .env.example          # Environment variable template (no real secrets)
│   └── pom.xml
├── frontend/                 # React + TypeScript + Vite + Tailwind app (planned in Stage 7)
├── docs/                     # Architecture, database design, and roadmap documentation
│   ├── PROJECT_OVERVIEW.md
│   ├── SYSTEM_ARCHITECTURE.md
│   ├── DATABASE_DESIGN.md
│   └── DEVELOPMENT_ROADMAP.md
├── .gitignore                # Ignores secrets, build outputs, IDE files, and dependencies
└── README.md                 # Project introduction, setup, and status
```

---

## MySQL Configuration & Migrations

LogiFlow uses **MySQL 8** and **Flyway** for versioned database migrations:

- **Schema Ownership:** Flyway automatically applies SQL migrations from `backend/src/main/resources/db/migration/` on startup.
- **Initial Migration (`V1__create_initial_schema.sql`):** Creates the 6 core Stage 2 tables:
  - `partners`
  - `users`
  - `upload_jobs`
  - `shipments` (enforces `UNIQUE (partner_id, shipment_id)`)
  - `validation_errors`
  - `processing_logs`
- **Hibernate Validation:** `spring.jpa.hibernate.ddl-auto=validate` ensures JPA entities strictly match the Flyway-managed schema without modifying tables automatically.
- **Database Creation:** Create the empty target database in MySQL 8 before starting the backend:
  ```sql
  CREATE DATABASE IF NOT EXISTS logiflow_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;
  ```

---

## Environment Variables

Do **not** commit real passwords or credentials. Configure the following environment variables (see `backend/.env.example`):

| Variable | Default | Description |
| --- | --- | --- |
| `SERVER_PORT` | `8080` | HTTP port for the Spring Boot backend |
| `DB_HOST` | `localhost` | MySQL server hostname |
| `DB_PORT` | `3306` | MySQL server port |
| `DB_NAME` | `logiflow_db` | Target MySQL database name |
| `DB_USERNAME` | *(none)* | MySQL username |
| `DB_PASSWORD` | *(none)* | MySQL password |

---

## Backend Startup & Build Instructions

From `D:\LogiFlow\backend`:

1. Set the required database environment variables (`DB_USERNAME`, `DB_PASSWORD`, and optionally `DB_HOST`, `DB_PORT`, `DB_NAME`).
2. Run Maven build and tests:
   ```powershell
   mvn clean
   mvn test
   mvn package
   ```
3. Start the backend server:
   ```powershell
   mvn spring-boot:run
   ```
4. Verify health endpoints:
   - Application health: `GET http://localhost:8080/api/health`
   - Actuator health: `GET http://localhost:8080/actuator/health`

---

## Current Implementation Status

- **Stage 1 (Completed):** Environment check, repository structure, Git setup, and architecture documentation.
- **Stage 2 (Completed):** Spring Boot 3.x Maven project, layered `com.logiflow` packages, Flyway `V1__create_initial_schema.sql` (6 tables), JPA entities & repositories with `ddl-auto=validate`, `GET /api/health`, Actuator health, `@RestControllerAdvice` error foundation, and unit/WebMvc tests. *(Live MySQL execution requires configuring `DB_USERNAME` and `DB_PASSWORD` for `logiflow_db`.)*
- **Stages 3–8 (Pending):** Authentication/JWT, partner isolation, AWS S3 upload integration, Spring Batch CSV processing, reporting APIs, React dashboard, and Testcontainers integration testing.

---

## Documentation & Development Roadmap

- [Project Overview](docs/PROJECT_OVERVIEW.md) — Business problem, solution, users, v1 scope, and postponed features.
- [System Architecture](docs/SYSTEM_ARCHITECTURE.md) — Modular monolith design, layered backend, S3 & MySQL roles, CSV batch flow, security, and error handling.
- [Database Design](docs/DATABASE_DESIGN.md) — Conceptual schema and relationships for all core tables.
- [Development Roadmap](docs/DEVELOPMENT_ROADMAP.md) — Stage-by-stage implementation plan from Stage 1 through Stage 8.
