# MetriX — Home Lab & System Monitor

Desktop monitoring application built for **PAZ1c (UPJŠ)** using **Java 21**, **JavaFX 21**, **AtlantaFX**, **PostgreSQL 15 + TimescaleDB**, **Spring JdbcTemplate**, **HikariCP**, **Spring Security BCrypt**, **JUnit 5**, and **TestContainers**.

## Key Features

- **Real-Time Telemetry & TimescaleDB Hypertables** — Multi-threaded `MetricScheduler` (`ScheduledExecutorService`) collects CPU, RAM, Disk, and Temperature metrics via `MetricSimulator`, stores them in batches into a TimescaleDB hypertable, and aggregates historical intervals (`15m`, `1h`, `6h`, `24h`) using native `time_bucket(...)` queries.
- **Alert Engine & Incident Lifecycle** — Evaluates metric rules (`GT`, `GTE`, `LT`, `LTE`) with `INACTIVE → PENDING → FIRING` duration tracking and cooldown deduplication. Automatically switches affected servers to `WARNING` and restores them to `ONLINE` once all open incidents are resolved (`OPEN → ACKNOWLEDGED → RESOLVED`).
- **Role-Based & Row-Level Access Control** — BCrypt authentication (`ADMIN`, `OPERATOR`, `VIEWER`) combined with per-server access grants (`READ_ONLY`, `MANAGE`).
- **5-Screen JavaFX Desktop UI**:
    - **Login** — Async authentication (`javafx.concurrent.Task`), live language/theme switchers, and automatic profile preference restoration.
    - **Dashboard** — Live KPI cards, real-time server cards with progress bars and colored tags, tag filter, and recent alerts feed.
    - **Live Analytics** — Dual real-time line charts (`CPU/RAM/Disk %` & `Temperature °C`), period `AVG`/`MAX` statistics, and a **Simulate Load Spike** action for live alert demonstrations.
    - **Servers & Services** — Master-Detail management of servers, Docker service containers (`Start`/`Stop`), Maintenance Mode, Locations, and Tags.
    - **Alerts & Incidents** — Paginated incident log with severity highlighting, incident workflow actions, and Alert Rule CRUD.
    - **Settings & Users** — Persistent theme (*Primer Light* / *Primer Dark*), live language switcher (**EN / SK / UA**), dynamic polling interval (`1s / 2s / 5s`), self-service password change, and Admin user/server-access management.

## Tech Stack

| Layer | Technologies |
|---|---|
| **Language & Build** | Java 21, Maven 3.9+, Lombok |
| **Desktop UI** | JavaFX 21 (FXML), AtlantaFX (`PrimerLight` / `PrimerDark`), Ikonli (Bootstrap Icons) |
| **Database & Persistence** | PostgreSQL 15 + TimescaleDB, Spring `JdbcTemplate`, HikariCP |
| **Security & Logging** | Spring Security BCrypt (`BCrypt`), SLF4J + Logback (structured key-value logs) |
| **Testing & CI** | JUnit 5, AssertJ, TestContainers (TimescaleDB), GitHub Actions |

## Architecture Overview

The codebase follows **Vertical Slice Architecture** under `sk.upjs.ics.metrix`:

- **Domain & Persistence Slices:** `alerts`, `containers`, `incidents`, `locations`, `metrics`, `security`, `servers`, `tags`, `users`, plus shared `pagination` and `exceptions`.
- **Background Engine (`engine`):** Thread-safe `EventBus` (Publish-Subscribe), `Validators`, `MetricSimulator`, and `MetricScheduler`.
- **Dependency Wiring (`Factory` & `AppConfig`):** Thread-safe `enum` Singleton with lazy initialization, HikariCP pool configuration (`System Property → Env Var → application.properties → default`), and clean shutdown ordering (`MetricScheduler.stop()` before closing `HikariDataSource`).
- **UI Layer (`ui`):** `ThemeManager`, reactive `I18nManager` (`StringBinding`), `DisposableController` lifecycle for leak-free `EventBus` unsubscription, and dedicated services (`LoginService`, `DashboardService`, `AnalyticsService`, `ServersService`, `AlertsService`, `SettingsService`).

## Prerequisites

- **JDK 21**
- **Maven 3.9+**
- **Docker & Docker Compose** (must be running for both the app database and TestContainers integration tests)

## Quick Start

1. **Start TimescaleDB** (automatically initializes `docker/init/01_schema.sql` and seeds demo data from `docker/init/02_seed.sql`):
   ```bash
   docker compose up -d
   ```

2. **Run the application**:
   ```bash
   mvn clean javafx:run
   ```
   *(When launching directly from IntelliJ IDEA, run `sk.upjs.ics.metrix.IDELauncher`.)*

## Demo Accounts (Seeded by `02_seed.sql`)

| Username | Email | Password | Role | Default Theme / Language |
|---|---|---|---|---|
| `admin` | `admin@metrix.local` | `Admin123!Metrix` | `ADMIN` | Dark / EN |
| `operator` | `operator@metrix.local` | `Oper123!Metrix` | `OPERATOR` | Dark / SK |
| `viewer` | `viewer@metrix.local` | `View123!Metrix` | `VIEWER` | Light / UA |

To create an additional administrator via CLI, run `sk.upjs.ics.metrix.security.InitAdminGenerator`.

## Running Tests

Make sure Docker is running, then execute the full suite (**118 unit and TestContainers integration tests**):

```bash
mvn clean verify
```

## Resetting the Database

To wipe the PostgreSQL volume and re-seed a clean database from scratch:

```bash
docker compose down -v
docker compose up -d
```

## Configuration

Database connection parameters can be overridden via JVM properties (`-DDB_JDBC=...`), environment variables (`.env`), or `src/main/resources/application.properties`:

- `DB_JDBC` / `db.url` (default: `jdbc:postgresql://localhost:5432/metrix?stringtype=unspecified`)
- `DB_USER` / `db.user` (default: `metrix`)
- `DB_PASSWORD` / `db.password` (default: `metrix`)
- `DB_PORT` (Docker Compose host port, default: `5432`)