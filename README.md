# MetriX — Home Lab & System Monitor

Desktop monitoring application built for **PAZ1c (UPJŠ)** using **Java 21**, **JavaFX 21**, **AtlantaFX**, **Javalin 6 REST API**, **PostgreSQL 15 + TimescaleDB**, **Spring JdbcTemplate**, **HikariCP**, **Spring Security BCrypt**, **JUnit 5**, and **TestContainers**.

## Key Features

- **3-Tier REST DAO Architecture** — The JavaFX desktop client communicates with an external **MetriX REST API** (`Javalin 6` + `Jackson`, running in Docker Compose) via 10 `Rest*Dao` implementations (`dao.mode=REST`). The REST server persists data into PostgreSQL/TimescaleDB via `Postgres*Dao` (`Spring JdbcTemplate` + `HikariCP`). Direct `dao.mode=JDBC` fallback is also supported through `Factory`.
- **Real Docker Engine & Hybrid Telemetry** — Multi-threaded `MetricScheduler` (`ScheduledExecutorService`) supports `HYBRID` (default), `DOCKER`, and `SIMULATOR` modes:
    - In **`HYBRID`** mode, `local-docker-host` (`127.0.0.1`) collects real CPU, RAM, disk, container status, and Linux `/sys/class/thermal` temperature directly from the local Docker Engine (Unix domain socket on Linux/macOS, Windows Named Pipe on Windows) and synchronizes containers into the database.
    - Synthetic demo nodes (`192.168.10.x`) and **Simulate Load Spike** demonstrations are handled by `MetricSimulator`.
- **TimescaleDB Hypertables** — Telemetry is stored in batches into the `metric_logs` hypertable and aggregated across `15m`, `1h`, `6h`, and `24h` windows using native `time_bucket(...)` queries.
- **Alert Engine & Incident Lifecycle** — Evaluates metric rules (`GT`, `GTE`, `LT`, `LTE`) with `INACTIVE -> PENDING -> FIRING` duration tracking and cooldown deduplication. Automatically switches affected servers to `WARNING` and restores them to `ONLINE` once all open incidents are resolved (`OPEN -> ACKNOWLEDGED -> RESOLVED`).
- **Role-Based & Row-Level Access Control** — BCrypt authentication (`ADMIN`, `OPERATOR`, `VIEWER`) combined with per-server access grants (`READ_ONLY`, `MANAGE`).
- **Internationalization (i18n) & Themes** — Auto-detects system language (`SK` / `UA` / fallback `EN`) and system dark/light theme on startup, with live switching (*Primer Light* / *Primer Dark*, **SK / EN / UA**) without restarting the application.
- **6-Module JavaFX Desktop UI + Modal Dialogs**:
    - **Login** — Async authentication (`javafx.concurrent.Task`), live language/theme switchers, and profile preference restoration.
    - **Dashboard** — Live KPI cards, real-time server cards with progress bars and colored tags, tag filter, and recent alerts feed.
    - **Live Analytics** — Dual real-time line charts (`CPU/RAM/Disk %` & `Temperature °C`), period `AVG`/`MAX` statistics, and **Simulate Load Spike**.
    - **Servers & Services** — Master-Detail management of servers, Docker containers (`Start`/`Stop`), Maintenance Mode, Locations dialog, and Tags dialog (`ColorPicker`).
    - **Alerts & Incidents** — Paginated incident log with severity highlighting, incident workflow actions, and Alert Rule CRUD.
    - **Settings & Users** — Persistent theme, live language switcher, dynamic polling interval (`1s / 2s / 5s`), self-service password change, and Admin user/server-access matrix.

## Tech Stack

| Layer | Technologies |
|---|---|
| **Language & Build** | Java 21, Maven 3.9+, Lombok |
| **Desktop UI** | JavaFX 21 (FXML), AtlantaFX (`PrimerLight` / `PrimerDark`), Ikonli (Bootstrap Icons) |
| **REST API & Client** | Javalin 6, Jackson (`jackson-datatype-jsr310`), Java `HttpClient` |
| **Database & Persistence** | PostgreSQL 15 + TimescaleDB, Spring `JdbcTemplate`, HikariCP |
| **Security & Logging** | Spring Security BCrypt, SLF4J + Logback (structured key-value logs) |
| **Testing & CI** | JUnit 5, AssertJ, TestContainers (TimescaleDB), GitHub Actions |

## Prerequisites

- **JDK 21**
- **Maven 3.9+**
- **Docker Engine & Docker Compose**

## Quick Start

1. **Start TimescaleDB and the MetriX REST API server** (initializes `01_schema.sql`, seeds demo data from `02_seed.sql`, and starts `metrix-api` on `http://localhost:8080`):
   ```bash
   docker compose up -d --build
   ```

2. **Run the JavaFX desktop client**:
   ```bash
   mvn clean javafx:run
   ```
   *(When launching directly from IntelliJ IDEA, run `sk.upjs.ics.metrix.IDELauncher`.)*

3. **Run stress test for CPU checking real docker metrics**:
    ```bash
    docker run --rm --name metrix-stress-cpu alpine sh -c "yes > /dev/null & yes > /dev/null & sleep 45"
    ```
4. **Run stress test for RAM checking real docker metrics**:
    ```bash
   docker run --rm --name metrix-stress-ram alpine awk "BEGIN { for(i=0;i<25000000;i++) a[i]=i; system(\"sleep 45\") }"
    ```
5. **Run stress test for disk checking real docker metrics**:
    ```bash
   docker run --rm --name metrix-stress-disk alpine sh -c "dd if=/dev/zero of=/tmp/test.bin bs=1M count=2048 && sleep 30"
    ```

## Demo Accounts (Seeded by `02_seed.sql`)

| Username | Email | Password | Role | Default Theme / Language |
|---|---|---|---|---|
| `admin` | `admin@metrix.local` | `Admin123!Metrix` | `ADMIN` | Dark / EN |
| `operator` | `operator@metrix.local` | `Oper123!Metrix` | `OPERATOR` | Dark / SK |
| `viewer` | `viewer@metrix.local` | `View123!Metrix` | `VIEWER` | Light / UA |

To create an additional administrator via CLI, run `sk.upjs.ics.metrix.security.InitAdminGenerator`.

## Running Tests

Make sure Docker is running, then execute the full unit, TestContainers DAO, Docker telemetry, and REST DAO integration test suite:

```bash
mvn clean verify
```

## Resetting the Database

To wipe the PostgreSQL volume and re-seed a clean database from scratch:

```bash
docker compose down -v
docker compose up -d --build
```

## Configuration

Parameters can be overridden via JVM properties (`-DKEY=...`), environment variables (`.env`), or `src/main/resources/application.properties`:

- `DAO_MODE` / `dao.mode` — `REST` (default for GUI) or `JDBC` (direct DB connection)
- `API_BASE_URL` / `api.baseUrl` — REST API base URL (default: `http://localhost:8080`)
- `API_PORT` / `api.port` — REST API server/container port (default: `8080`)
- `METRICS_MODE` / `metrics.mode` — `HYBRID` (default), `DOCKER`, or `SIMULATOR`
- `DOCKER_HOST` / `docker.host` — optional override (blank = automatic OS socket/pipe detection)
- `DB_JDBC` / `db.url` — PostgreSQL JDBC URL (default: `jdbc:postgresql://localhost:5432/metrix?stringtype=unspecified`)
- `DB_USER` / `db.user`, `DB_PASSWORD` / `db.password`, `DB_PORT`
