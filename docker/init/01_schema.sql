CREATE EXTENSION IF NOT EXISTS timescaledb;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. ENUM TYPES
CREATE TYPE user_role           AS ENUM ('ADMIN', 'OPERATOR', 'VIEWER');
CREATE TYPE theme_mode          AS ENUM ('LIGHT', 'DARK');
CREATE TYPE app_language        AS ENUM ('SK', 'EN', 'UA');
CREATE TYPE server_status       AS ENUM ('ONLINE', 'OFFLINE', 'WARNING', 'MAINTENANCE');
CREATE TYPE container_status    AS ENUM ('RUNNING', 'STOPPED', 'CRASHED');
CREATE TYPE metric_type         AS ENUM ('CPU', 'RAM', 'DISK', 'TEMP');
CREATE TYPE comparison_operator AS ENUM ('GT', 'GTE', 'LT', 'LTE');
CREATE TYPE severity_level      AS ENUM ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL');
CREATE TYPE incident_status     AS ENUM ('OPEN', 'ACKNOWLEDGED', 'RESOLVED');
CREATE TYPE access_level        AS ENUM ('READ_ONLY', 'MANAGE');

-- 2. AUTO-UPDATE updated_at TRIGGER
CREATE OR REPLACE FUNCTION trigger_set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 3. USERS & PREFERENCES (1:1)
CREATE TABLE app_users (
    id            BIGSERIAL    PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    email         VARCHAR(150) NOT NULL UNIQUE,
    password_hash VARCHAR(60)  NOT NULL,
    role          user_role    NOT NULL DEFAULT 'OPERATOR',
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE user_preferences (
    user_id           BIGINT       PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
    theme             theme_mode   NOT NULL DEFAULT 'DARK',
    language          app_language NOT NULL DEFAULT 'EN',
    poll_interval_sec INT          NOT NULL DEFAULT 2 CHECK (poll_interval_sec IN (1, 2, 5)),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TRIGGER trg_user_preferences_updated_at
    BEFORE UPDATE ON user_preferences
    FOR EACH ROW EXECUTE FUNCTION trigger_set_updated_at();

-- 4. INFRASTRUCTURE: LOCATIONS, SERVERS, TAGS (M:N), ACCESS (M:N), CONTAINERS
CREATE TABLE locations (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(100) NOT NULL UNIQUE,
    room_number VARCHAR(50),
    description TEXT
);

CREATE TABLE servers (
    id              BIGSERIAL     PRIMARY KEY,
    name            VARCHAR(100)  NOT NULL,
    ip_address      VARCHAR(45)   NOT NULL UNIQUE,
    os              VARCHAR(100),
    cpu_cores       INT           NOT NULL DEFAULT 4   CHECK (cpu_cores > 0),
    total_ram_gb    INT           NOT NULL DEFAULT 16  CHECK (total_ram_gb > 0),
    total_disk_gb   INT           NOT NULL DEFAULT 512 CHECK (total_disk_gb > 0),
    status          server_status NOT NULL DEFAULT 'OFFLINE',
    polling_enabled BOOLEAN       NOT NULL DEFAULT TRUE,
    location_id     BIGINT        REFERENCES locations(id) ON DELETE SET NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_servers_location_id ON servers (location_id);
CREATE INDEX idx_servers_status      ON servers (status);

CREATE TRIGGER trg_servers_updated_at
    BEFORE UPDATE ON servers
    FOR EACH ROW EXECUTE FUNCTION trigger_set_updated_at();

CREATE TABLE tags (
    id        BIGSERIAL   PRIMARY KEY,
    name      VARCHAR(50) NOT NULL UNIQUE,
    color_hex VARCHAR(7)  NOT NULL DEFAULT '#3B82F6'
        CHECK (color_hex ~ '^#[0-9A-Fa-f]{6}$')
);

CREATE TABLE server_tags (
    server_id BIGINT NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
    tag_id    BIGINT NOT NULL REFERENCES tags(id)    ON DELETE CASCADE,
    PRIMARY KEY (server_id, tag_id)
);

CREATE INDEX idx_server_tags_tag_id ON server_tags (tag_id);

CREATE TABLE user_server_access (
    user_id      BIGINT       NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    server_id    BIGINT       NOT NULL REFERENCES servers(id)   ON DELETE CASCADE,
    access_level access_level NOT NULL DEFAULT 'READ_ONLY',
    granted_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, server_id)
);

CREATE INDEX idx_user_server_access_server_id ON user_server_access (server_id);

CREATE TABLE service_containers (
    id         BIGSERIAL        PRIMARY KEY,
    server_id  BIGINT           NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
    name       VARCHAR(100)     NOT NULL,
    image      VARCHAR(200)     NOT NULL DEFAULT 'alpine:latest',
    port       INT              CHECK (port BETWEEN 1 AND 65535),
    status     container_status NOT NULL DEFAULT 'STOPPED',
    updated_at TIMESTAMPTZ      NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_container_server_name UNIQUE (server_id, name)
);

CREATE UNIQUE INDEX uq_container_server_port
    ON service_containers (server_id, port)
    WHERE port IS NOT NULL;

CREATE INDEX idx_service_containers_server_id ON service_containers (server_id);

CREATE TRIGGER trg_service_containers_updated_at
    BEFORE UPDATE ON service_containers
    FOR EACH ROW EXECUTE FUNCTION trigger_set_updated_at();

-- 5. ALERTING & INCIDENT LIFECYCLE
CREATE TABLE alert_rules (
    id               BIGSERIAL           PRIMARY KEY,
    name             VARCHAR(120)        NOT NULL,
    server_id        BIGINT              NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
    created_by       BIGINT              REFERENCES app_users(id)        ON DELETE SET NULL,
    metric           metric_type         NOT NULL,
    operator         comparison_operator NOT NULL DEFAULT 'GT',
    threshold        DOUBLE PRECISION    NOT NULL,
    severity         severity_level      NOT NULL DEFAULT 'HIGH',
    duration_seconds INT                 NOT NULL DEFAULT 0  CHECK (duration_seconds >= 0),
    cooldown_seconds INT                 NOT NULL DEFAULT 60 CHECK (cooldown_seconds >= 0),
    is_active        BOOLEAN             NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ         NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_alert_rules_server_active
    ON alert_rules (server_id)
    WHERE is_active = TRUE;

CREATE TABLE incidents (
    id              BIGSERIAL       PRIMARY KEY,
    server_id       BIGINT          NOT NULL REFERENCES servers(id)            ON DELETE CASCADE,
    rule_id         BIGINT          REFERENCES alert_rules(id)                 ON DELETE SET NULL,
    container_id    BIGINT          REFERENCES service_containers(id)          ON DELETE SET NULL,
    acknowledged_by BIGINT          REFERENCES app_users(id)                   ON DELETE SET NULL,
    resolved_by     BIGINT          REFERENCES app_users(id)                   ON DELETE SET NULL,
    status          incident_status NOT NULL DEFAULT 'OPEN',
    severity        severity_level  NOT NULL DEFAULT 'HIGH',
    triggered_value DOUBLE PRECISION,
    message         VARCHAR(255)    NOT NULL,
    resolution_note TEXT,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    acknowledged_at TIMESTAMPTZ,
    resolved_at     TIMESTAMPTZ,
    CONSTRAINT chk_incident_ack_time
        CHECK (acknowledged_at IS NULL OR acknowledged_at >= created_at),
    CONSTRAINT chk_incident_resolve_time
        CHECK (resolved_at IS NULL OR resolved_at >= created_at),
    CONSTRAINT chk_incident_resolved_state
        CHECK (
            (status = 'RESOLVED' AND resolved_at IS NOT NULL) OR
            (status <> 'RESOLVED' AND resolved_at IS NULL)
        )
);

CREATE INDEX idx_incidents_server_active
    ON incidents (server_id, status)
    WHERE status <> 'RESOLVED';

CREATE INDEX idx_incidents_created_at_desc
    ON incidents (created_at DESC);

-- 6. TIME-SERIES METRICS (TimescaleDB Hypertable)
CREATE TABLE metric_logs (
    time        TIMESTAMPTZ      NOT NULL,
    server_id   BIGINT           NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
    cpu_usage   DOUBLE PRECISION NOT NULL CHECK (cpu_usage >= 0 AND cpu_usage <= 100),
    ram_usage   DOUBLE PRECISION NOT NULL CHECK (ram_usage >= 0 AND ram_usage <= 100),
    disk_usage  DOUBLE PRECISION NOT NULL CHECK (disk_usage >= 0 AND disk_usage <= 100),
    temperature DOUBLE PRECISION CHECK (temperature >= -50 AND temperature <= 150),
    PRIMARY KEY (time, server_id)
);

SELECT create_hypertable('metric_logs', 'time', if_not_exists => TRUE);

CREATE INDEX idx_metric_logs_server_time
    ON metric_logs (server_id, time DESC);