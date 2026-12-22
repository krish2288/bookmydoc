# BookMyDoc

BookMyDoc is a REST API for browsing doctors, checking suggested availability, booking and cancelling appointments with database-enforced double-booking protection, viewing patient history, and counting active bookings per doctor. Flyway creates the schema and inserts fictional seed data automatically on startup.

## Overview and Prerequisites

- Java `21` (`eclipse-temurin:21-jdk-alpine` / `21-jre-alpine` in Docker)
- Spring Boot `3.5.16`
- PostgreSQL `17.12` (Docker Compose and Testcontainers `1.21.4`)

| Workflow | Local JDK 21 | Local PostgreSQL 17 | Docker |
| --- | :---: | :---: | :---: |
| Run app + DB with Docker Compose | No | No | Yes |
| Run app without Docker | Yes | Yes | No |
| Run full Maven test suite | Yes | No | Yes |

## Run with Docker (Quick Start)

Run these commands from the repository root.

1. Copy `.env.example` to `.env` if `.env` does not already exist, then replace `replace_me` with a local password (`docker-compose.yml` fails if `POSTGRES_PASSWORD` is missing):

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.example .env }
   ```

2. Build and start PostgreSQL and the API:

   ```powershell
   docker compose --profile app up -d --build --wait
   ```

   Flyway applies `V1__create_tables.sql` (schema) and `V2__seed_data.sql` (`5` fictional doctors and `3` fictional patients) automatically. Because only the `postgres` service defines a health check, the Spring Boot app can take a few seconds to finish booting after Compose starts it.

3. Base URL: `http://localhost:8080` (bound to `127.0.0.1:8080`). Smoke check:

   ```powershell
   curl.exe http://localhost:8080/doctors
   ```

To stop the containers while keeping the database volume:

```powershell
docker compose --profile app down
```

## Run without Docker

Requires local JDK `21` and PostgreSQL `17` listening on `127.0.0.1:5432` (stop the Compose stack first if it is already using port `5432`).

1. In pgAdmin or `psql`, connect to the `postgres` database as a PostgreSQL administrator. Replace `<your_local_password>` with a local password, then run these statements separately with autocommit enabled:

   ```sql
   CREATE ROLE bookmydoc WITH LOGIN PASSWORD '<your_local_password>';
   CREATE DATABASE bookmydoc OWNER bookmydoc;
   ```

2. Ensure `.env` exists (copy `.env.example` only if `.env` is missing) and set `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` to match the role and database above. Spring Boot loads `.env` via `optional:file:.env[.properties]`.

3. From the repository root, start the app in PowerShell:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

   Leave that window open. Once Spring Boot has started, run the smoke check in a second PowerShell window:

   ```powershell
   curl.exe http://localhost:8080/doctors
   ```

This workflow runs the app without Docker. Running the full Maven test suite still requires Docker for Testcontainers.

## API and Postman

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/doctors` | List doctors. Supports optional `specialty` (case-insensitive, trimmed), `page`, `size`, and `sort` (`id`, `name`, `specialty`, `consultationFee`, `experienceYears` with `asc`/`desc`). |
| `GET` | `/doctors/{id}` | Get one doctor (`404` if missing). |
| `GET` | `/doctors/{id}/availability?date=YYYY-MM-DD` | List future unbooked 30-minute start times for the date (`09:00`–`16:30` IST; `404` if doctor missing, `400` if date missing/invalid). |
| `GET` | `/doctors/appointment-counts` | List every doctor with their `BOOKED` appointment count, highest first (`doctorId` ascending on ties). |
| `POST` | `/appointments` | Book an appointment (`201 Created`, `400` invalid input/past time, `404` missing doctor/patient, `409` slot already booked). |
| `GET` | `/appointments?patientId={id}` | List a patient's `BOOKED` and `CANCELLED` appointments, newest `appointmentTime` first. |
| `DELETE` | `/appointments/{id}` | Soft-cancel an appointment (`200 OK` with `CANCELLED` status; `404` if missing). |

Pagination defaults (`page=0`, `size=10`, max `100`) apply only when `page` or `size` is supplied; responses then include `X-Total-Count`, `X-Total-Pages`, `X-Page`, and `X-Page-Size` headers. Without `page` or `size`, all matching doctors are returned. Errors return RFC 9457 `ProblemDetail` JSON (`application/problem+json`).

For runnable request examples and assertions covering every endpoint (including error cases), import [postman/BookMyDoc.postman_collection.json](postman/BookMyDoc.postman_collection.json) (`BookMyDoc API`, Collection v2.1):

1. Check the `patientId` collection variable. It defaults to `1` on a fresh database (there is no patient-listing endpoint). If a reused database has different IDs, look them up and update `patientId`:
   - Docker Compose:

     ```powershell
     "SELECT id FROM patients ORDER BY id;" | docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
     ```

   - Native PostgreSQL (run in pgAdmin or `psql`):

     ```sql
     SELECT id FROM patients ORDER BY id;
     ```

2. Run the folders in order: **Doctors → Availability → Appointments → Reporting → Error Cases**. `List doctors` captures `doctorId`, the pre-request script sets future `Asia/Kolkata` values for `availabilityDate` and `appointmentTime`, and `Book appointment` captures `appointmentId`.
3. `Rebook cancelled slot` leaves an active `BOOKED` appointment. Before rerunning, cancel it with `DELETE /appointments/{{appointmentId}}` or change `availabilityDate` and `appointmentTime` to another unbooked future date.

### Application Workflow

```mermaid
flowchart TD
    Start["App startup"] --> Flyway["Flyway V1 schema and V2 seed data"]
    Flyway --> Browse["GET /doctors or GET /doctors/{id}"]
    Browse -.->|"optional, advisory only"| Avail["GET /doctors/{id}/availability?date=..."]
    Browse --> Book["POST /appointments"]
    Avail -.->|"suggests unbooked slots"| Book
    Book --> Valid{"Valid body and future IST time?"}
    Valid -- No --> E400["400 Bad Request"]
    Valid -- Yes --> Refs{"Doctor and patient exist?"}
    Refs -- No --> E404["404 Not Found"]
    Refs -- Yes --> Insert["INSERT BOOKED via saveAndFlush()"]
    Insert --> Slot{"uq_doctor_booked_slot conflict?"}
    Slot -- Yes --> E409["409 Conflict"]
    Slot -- No --> Created["201 Created (BOOKED)"]
    Created --> History["GET /appointments?patientId={id}"]
    Created --> Cancel["DELETE /appointments/{id}"]
    Cancel -- Missing --> E404
    Cancel -- Found --> Cancelled["200 OK (CANCELLED, row kept)"]
    Cancelled --> History
    Cancelled -->|"slot released"| Book
```

## Schema and Concurrent Double Booking

### Entity Relationship Diagram

```mermaid
erDiagram
    doctors ||--o{ appointments : "doctor_id (RESTRICT)"
    patients ||--o{ appointments : "patient_id (RESTRICT)"

    doctors {
        bigint id PK "identity"
        varchar name "100, NOT NULL"
        varchar specialty "100, NOT NULL"
        numeric consultation_fee "10,2, NOT NULL, >= 0"
        integer experience_years "NOT NULL, >= 0"
    }

    patients {
        bigint id PK "identity"
        varchar name "100, NOT NULL"
        varchar phone "20, NOT NULL"
        varchar email "255, NOT NULL"
    }

    appointments {
        bigint id PK "identity"
        bigint doctor_id FK "NOT NULL, ON DELETE RESTRICT"
        bigint patient_id FK "NOT NULL, ON DELETE RESTRICT"
        timestamp appointment_time "WITHOUT TIME ZONE, NOT NULL"
        varchar status "20, NOT NULL, BOOKED or CANCELLED"
        timestamptz created_at "NOT NULL, DEFAULT CURRENT_TIMESTAMP"
    }
```

Flyway manages three tables (`src/main/resources/db/migration/V1__create_tables.sql`):

- `doctors` and `patients` store doctor and patient records.
- `appointments` references both via `doctor_id` and `patient_id` foreign keys (`ON DELETE RESTRICT`), stores `appointment_time`, `status` (`BOOKED` or `CANCELLED`), and `created_at`, and indexes `patient_id` for history lookups.

One active booking per doctor and slot is enforced by PostgreSQL:

```sql
CREATE UNIQUE INDEX uq_doctor_booked_slot
    ON appointments (doctor_id, appointment_time)
    WHERE status = 'BOOKED';
```

There is no check-before-insert query or application lock. When two requests target the same doctor and slot at once, both call `saveAndFlush()` inside `@Transactional`. PostgreSQL admits one row and rejects the other with SQLState `23505` on `uq_doctor_booked_slot`. `AppointmentService` translates only that exact SQLState and constraint match into `BookingConflictException` (`HTTP 409`); other integrity errors propagate unchanged.

`DELETE /appointments/{id}` performs soft cancellation by updating `status` to `CANCELLED` (via JPA dirty checking; repeated calls are idempotent). Because `CANCELLED` rows fall outside the `WHERE status = 'BOOKED'` index predicate, the original record remains in patient history while the slot becomes bookable again.

### Concurrent Booking Sequence

```mermaid
sequenceDiagram
    participant CA as Client A
    participant CB as Client B
    participant App as Spring Boot API
    participant DB as PostgreSQL (uq_doctor_booked_slot)

    par Simultaneous requests for same doctor and slot
        CA->>App: POST /appointments (Tx A)
        App->>DB: saveAndFlush() INSERT BOOKED (Tx A)
    and
        CB->>App: POST /appointments (Tx B)
        App->>DB: saveAndFlush() INSERT BOOKED (Tx B)
    end

    Note over App,DB: Illustrative example (Tx A wins) — either transaction can win

    DB-->>App: Tx A insert succeeds
    App->>DB: Commit Tx A
    App-->>CA: 201 Created

    DB-->>App: Tx B rejected (SQLState 23505 on uq_doctor_booked_slot)
    Note over App: Translated to BookingConflictException
    App->>DB: Roll back Tx B
    App-->>CB: 409 Conflict
```

## Tests, Assumptions, and Scope

Run the full suite from Windows PowerShell:

```powershell
.\mvnw.cmd clean test
```

- Requires local JDK `21` and Docker Desktop running.
- Database-backed tests import `src/test/java/com/bookmydoc/TestcontainersConfiguration.java`, which uses `@ServiceConnection` to start temporary `postgres:17.12` containers on ephemeral ports and run Flyway `V1` and `V2`. Docker Compose and `.env` are not needed for tests.
- Unit tests and MockMvc controller slice tests do not start Docker or a database.

**Assumptions:**

- **Timezone:** Validation and availability use `Asia/Kolkata` via the `clinicClock` bean. Maven and the Docker image set `-Duser.timezone=UTC` so PostgreSQL 17 receives a canonical timezone name rather than a legacy alias such as `Asia/Calcutta`.
- **Availability:** Fixed advisory window of `09:00`–`17:00` IST in 30-minute intervals (`09:00`–`16:30`, max `16` slots per doctor per day). `POST /appointments` accepts any strictly future timestamp.
- **Counts:** `GET /doctors/appointment-counts` counts `BOOKED` appointments across all dates, excludes `CANCELLED`, and includes zero-booking doctors via a `LEFT JOIN ... ON` filter.

**Scope and next step:** This repository is a local assessment implementation, not a production-ready deployment. It intentionally omits authentication, authorization, a patient-listing endpoint, and doctor-specific schedules or holidays; adding authentication and role-based access control is the primary next step before exposing it beyond localhost.
