# LogiFlow – Project Overview

## 1. Project Purpose

**LogiFlow** is a Logistics Data Quality & Automation Platform designed to help logistics teams reliably collect, validate, clean, and store shipment data submitted as CSV files by external logistics partners.

Instead of manually opening spreadsheets, fixing formatting mistakes, and hunting for duplicate shipment IDs, LogiFlow automates the entire ingestion pipeline—giving operations teams clean, trustworthy shipment data and giving partners clear, actionable feedback when rows fail validation.

---

## 2. Business Problem

In day-to-day logistics operations, carriers, freight forwarders, and warehouse partners routinely send shipment updates in CSV format. In practice, this creates several recurring problems:

- **Inconsistent file formats:** Different partners use different column headers (e.g., `shipment_id` vs. `AWB_Number`) and date/weight formats.
- **Incomplete or invalid records:** Files often arrive with missing shipment IDs, invalid location codes, negative weights, or malformed dates.
- **Duplicate submissions:** Partners sometimes re-upload an entire daily file or resend shipments that were already recorded, causing double-counting or database conflicts.
- **Slow manual triage:** Operations teams spend hours inspecting spreadsheets to figure out which rows failed and why.
- **Large file failures:** Naive upload handlers load whole CSV files into memory at once, causing timeouts or out-of-memory crashes on large partner batches.
- **Lack of visibility and isolation:** Without a centralized system, it is hard to track who uploaded what, when it ran, and ensure one partner never sees another partner's data.

---

## 3. Proposed Solution

LogiFlow solves these problems using a **modular monolith** web application:

1. **Secure Upload & Private Archival:** Authenticated users upload CSV files through a web dashboard. The raw file is stored privately in **AWS S3** for auditability and safe reprocessing.
2. **Partner-Specific Column Mapping:** Each partner can have configurable column mappings (`partner_mappings`) so varied CSV headers map cleanly to LogiFlow's standard shipment model.
3. **Batch Processing for Scale:** Instead of loading the entire file into RAM, **Spring Batch** and **Apache Commons CSV** stream and process rows in manageable chunks (batches).
4. **Automated Validation & Duplicate Detection:** Every row is checked against configured `validation_rules` and checked for duplicates within that partner's existing shipments.
5. **Separated Outcomes:**
   - **Valid records** are saved to the `shipments` table in **MySQL 8**.
   - **Invalid or duplicate records** are recorded in `validation_errors` with the exact row number, field name, and a plain-English error reason.
6. **Operational Dashboard:** A **React + TypeScript** dashboard displays upload job statuses, pass/fail counts, processing logs, and downloadable or viewable error reports—strictly scoped by user role and partner ownership.

---

## 4. Intended Users

| User Role | Description | Primary Responsibilities & Access |
| --- | --- | --- |
| **Platform Admin (`ADMIN`)** | Internal operations lead or system administrator | Manage partners, configure partner column mappings and validation rules, view all upload jobs, monitor processing logs, and manage users. |
| **Operations Analyst (`OPS_USER`)** | Internal logistics coordinator | Review validation errors across assigned/managed partners, trigger safe retries, and verify clean shipment ingestion. |
| **Logistics Partner (`PARTNER_USER`)** | External carrier or fulfillment partner representative | Upload CSV shipment files for their own partner organization, monitor their own job progress, and inspect validation errors for their own uploads only. |

> **Partner-Level Isolation:** A partner user can never view, download, or modify files, shipments, or errors belonging to another partner.

---

## 5. Main Features

- **Role-Based Authentication:** Secure login using **Spring Security** and stateless **JWT** tokens.
- **Partner Onboarding & Mapping:** Register partners and map partner-specific CSV columns to standard shipment fields.
- **Configurable Validation Rules:** Enforce required fields, data types, allowed status codes, weight/value bounds, and date formats.
- **Private CSV Upload & Storage:** Upload CSV files via REST API and store raw files privately in AWS S3 (no public URLs).
- **Chunked Batch Ingestion:** Process small or large CSV files reliably with Spring Batch, supporting safe retries without duplicating valid rows.
- **Per-Partner Duplicate Prevention:** Enforce shipment uniqueness per partner so two different partners do not collide, while duplicates within the same partner are caught cleanly.
- **Detailed Error Reporting:** Persist row-level error reasons (`validation_errors`) and job lifecycle events (`processing_logs`).
- **Interactive Dashboard:** React UI to upload files, track job status, inspect valid vs. rejected summaries, and review errors.
- **API Documentation:** Interactive REST API documentation via Swagger / OpenAPI.

---

## 6. Technology Stack

| Layer | Technology | Why It Was Chosen (Simple Explanation) |
| --- | --- | --- |
| **Backend Framework** | Java 21 + Spring Boot 3.x | Industry-standard, strongly typed, and provides built-in support for web APIs, security, database access, and batch jobs. |
| **Web & Security** | Spring Web, Spring Security, JWT | Clean REST controllers and stateless token authentication suited for a React SPA. |
| **Data Access** | Spring Data JPA (Hibernate) | Simplifies mapping Java domain objects to MySQL tables without writing repetitive boilerplate SQL. |
| **Batch Engine** | Spring Batch | Built specifically to read, validate, and write large files in chunks with built-in job tracking and restart/retry support. |
| **CSV Parsing** | Apache Commons CSV | Battle-tested, lightweight streaming CSV parser that handles quotes, escaping, and headers reliably. |
| **Database** | MySQL 8 | Reliable relational database ideal for structured shipment data, foreign keys, unique constraints, and Spring Batch metadata. |
| **Cloud Storage** | AWS S3 | Durable, private object storage for archiving uploaded CSV files separately from the database. |
| **Frontend** | React, TypeScript, Vite, Tailwind CSS | Fast development workflow, type safety to catch UI bugs early, and utility-first styling for a clean dashboard. |
| **Testing** | JUnit 5, Mockito, Testcontainers | Unit tests (JUnit/Mockito) plus real MySQL integration tests (Testcontainers) so tests match production behavior. |
| **API Docs** | Swagger / OpenAPI (springdoc) | Auto-generates interactive API documentation directly from Spring Boot controllers. |
| **Build Tool** | Maven | Standard dependency management and build lifecycle for Java/Spring projects. |

---

## 7. Scope of the First Version (v1)

Version 1 focuses on delivering a rock-solid, end-to-end core workflow:

1. **Modular Monolith Backend:** One deployable Spring Boot application organized into clean internal modules (`auth`, `partner`, `upload`, `batch`, `shipment`, `reporting`).
2. **Authentication & Authorization:** JWT login, role-based endpoints, and strict partner-level data isolation.
3. **Partner Configuration:** CRUD APIs for partners, CSV column mappings, and validation rules.
4. **CSV Upload & Private S3 Storage:** Upload endpoint that saves the raw CSV to a private AWS S3 bucket and creates an `upload_jobs` entry.
5. **Spring Batch Validation & Ingestion:** Asynchronous or triggered batch execution that reads the CSV in chunks, validates rows, prevents per-partner duplicates, inserts valid `shipments`, and logs `validation_errors` and `processing_logs`.
6. **Safe Retries:** Ability to safely re-run a failed job without inserting duplicate shipments.
7. **React Dashboard:** Login page, CSV upload form, job status list, job detail view (valid counts + error table), and basic partner/mapping management for admins.
8. **Automated Tests & OpenAPI Docs:** Unit tests, repository/integration tests with Testcontainers, and Swagger UI.

---

## 8. Features Intentionally Postponed

To keep v1 focused, maintainable, and easy to learn and operate, the following are **intentionally excluded** from v1:

- **Microservices Architecture:** Splitting into multiple services adds network complexity, distributed transactions, and deployment overhead that a single modular monolith avoids.
- **Apache Kafka / External Message Brokers:** Spring Batch job execution inside the monolith is sufficient for v1 workloads without managing broker clusters.
- **Kubernetes Orchestration:** Container orchestration is unnecessary complexity before the application and its traffic patterns mature.
- **Redis Caching:** MySQL 8 with proper indexing will handle v1 query loads comfortably without adding cache invalidation complexity.
- **Machine Learning / AI Anomaly Detection:** Deterministic, rule-based validation is transparent, predictable, and easy for partners to understand.
- **Real-Time WebSockets / Push Notifications:** Simple status polling in the React dashboard is reliable and much simpler to build and debug in v1.
- **Multi-Format Ingestion (Excel/EDI/XML) & Outbound Webhooks:** v1 focuses exclusively on CSV ingestion and dashboard reporting.
