-- 1. Users & Preferences
INSERT INTO app_users (username, email, password_hash, role, is_active) VALUES
    ('admin',    'admin@metrix.local',    crypt('Admin123!Metrix', gen_salt('bf', 10)), 'ADMIN',    TRUE),
    ('operator', 'operator@metrix.local', crypt('Oper123!Metrix',  gen_salt('bf', 10)), 'OPERATOR', TRUE),
    ('viewer',   'viewer@metrix.local',   crypt('View123!Metrix',  gen_salt('bf', 10)), 'VIEWER',   TRUE);

INSERT INTO user_preferences (user_id, theme, language, poll_interval_sec)
SELECT id,
       CASE username WHEN 'viewer' THEN 'LIGHT'::theme_mode ELSE 'DARK'::theme_mode END,
       CASE username WHEN 'operator' THEN 'SK'::app_language WHEN 'viewer' THEN 'UA'::app_language ELSE 'EN'::app_language END,
       2
FROM app_users;

-- 2. Locations
INSERT INTO locations (name, room_number, description) VALUES
    ('Main Rack',   'RACK-A1', 'Primary 42U server cabinet with redundant UPS'),
    ('Home Office', 'ROOM-02', 'Workstation and local Docker development nodes'),
    ('Garage Lab',  'GAR-01',  'High-noise compute and NAS storage shelf');

-- 3. Servers
INSERT INTO servers (name, ip_address, os, cpu_cores, total_ram_gb, total_disk_gb, status, polling_enabled, location_id) VALUES
    ('local-docker-host',  '127.0.0.1',     'Local Docker Engine',  8,  16,   512, 'ONLINE',      TRUE,  (SELECT id FROM locations WHERE name = 'Home Office')),
    ('proxmox-core-01',    '192.168.10.10', 'Proxmox VE 8.2',       16, 64,  4000, 'ONLINE',      TRUE,  (SELECT id FROM locations WHERE name = 'Main Rack')),
    ('proxmox-core-01',    '192.168.10.10', 'Proxmox VE 8.2',       16, 64,  4000, 'ONLINE',      TRUE,  (SELECT id FROM locations WHERE name = 'Main Rack')),
    ('db-timescale-01',    '192.168.10.11', 'Ubuntu 24.04 LTS',     8,  32,  2000, 'ONLINE',      TRUE,  (SELECT id FROM locations WHERE name = 'Main Rack')),
    ('docker-edge-01',     '192.168.10.20', 'Debian 12 Bookworm',   8,  16,  1000, 'WARNING',     TRUE,  (SELECT id FROM locations WHERE name = 'Home Office')),
    ('nas-truenas-01',     '192.168.10.30', 'TrueNAS SCALE 24',     6,  32, 16000, 'ONLINE',      TRUE,  (SELECT id FROM locations WHERE name = 'Garage Lab')),
    ('gpu-worker-01',      '192.168.10.40', 'Ubuntu 22.04 LTS',     12, 64,  2000, 'MAINTENANCE', FALSE, (SELECT id FROM locations WHERE name = 'Garage Lab'));

-- 4. Tags & Server-Tags (M:N)
INSERT INTO tags (name, color_hex) VALUES
    ('production',  '#EF4444'),
    ('database',    '#8B5CF6'),
    ('docker-host', '#0EA5E9'),
    ('storage',     '#10B981'),
    ('gpu-node',    '#F59E0B');

INSERT INTO server_tags (server_id, tag_id)
SELECT s.id, t.id
FROM (VALUES
    ('local-docker-host', 'docker-host'),
    ('proxmox-core-01',   'production'),
    ('proxmox-core-01',   'docker-host'),
    ('db-timescale-01',    'production'),
    ('db-timescale-01',     'database'),
    ('docker-edge-01',      'docker-host'),
    ('nas-truenas-01',      'storage'),
    ('nas-truenas-01',      'production'),
    ('gpu-worker-01',      'gpu-node')
) AS mapping(server_name, tag_name)
JOIN servers s ON s.name = mapping.server_name
JOIN tags    t ON t.name = mapping.tag_name;

-- 5. User-Server Access (M:N with access_level)
INSERT INTO user_server_access (user_id, server_id, access_level)
SELECT u.id, s.id, mapping.lvl::access_level
FROM (VALUES
    ('operator', 'local-docker-host', 'MANAGE'),
    ('viewer',   'local-docker-host', 'READ_ONLY'),
    ('operator', 'proxmox-core-01', 'MANAGE'),
    ('operator', 'db-timescale-01', 'READ_ONLY'),
    ('operator', 'docker-edge-01',  'MANAGE'),
    ('viewer',   'proxmox-core-01', 'READ_ONLY'),
    ('viewer',   'docker-edge-01',  'READ_ONLY')
) AS mapping(uname, sname, lvl)
JOIN app_users u ON u.username = mapping.uname
JOIN servers   s ON s.name     = mapping.sname;

-- 6. Service Containers
INSERT INTO service_containers (server_id, name, image, port, status) VALUES
    ((SELECT id FROM servers WHERE name = 'proxmox-core-01'), 'traefik-proxy',  'traefik:v3.1',                       443,   'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'proxmox-core-01'), 'portainer-ce',   'portainer/portainer-ce:latest',      9443,  'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'db-timescale-01'), 'timescaledb',    'timescale/timescaledb:latest-pg15',  5432,  'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'db-timescale-01'), 'pgbouncer',      'edoburu/pgbouncer:latest',           6432,  'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'docker-edge-01'),  'nginx-gateway',  'nginx:1.27-alpine',                    80,    'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'docker-edge-01'),  'redis-cache',    'redis:7-alpine',                     6379,  'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'docker-edge-01'),  'worker-sync',    'metrix/sync-worker:1.4',             NULL,  'CRASHED'),
    ((SELECT id FROM servers WHERE name = 'nas-truenas-01'),  'minio-s3',       'minio/minio:latest',                 9000,  'RUNNING'),
    ((SELECT id FROM servers WHERE name = 'gpu-worker-01'),   'ollama-runtime', 'ollama/ollama:latest',               11434, 'STOPPED');

-- 7. Alert Rules
INSERT INTO alert_rules (name, server_id, created_by, metric, operator, threshold, severity, duration_seconds, cooldown_seconds, is_active) VALUES
    ('Local Docker High CPU', (SELECT id FROM servers WHERE name = 'local-docker-host'), (SELECT id FROM app_users WHERE username = 'admin'), 'CPU', 'GT', 80.0, 'HIGH', 5, 60, TRUE),
    ('High CPU on Proxmox',   (SELECT id FROM servers WHERE name = 'proxmox-core-01'),   (SELECT id FROM app_users WHERE username = 'admin'),    'CPU',  'GT',  85.0, 'HIGH',     10, 120, TRUE),
    ('DB RAM Critical',       (SELECT id FROM servers WHERE name = 'db-timescale-01'),   (SELECT id FROM app_users WHERE username = 'admin'),    'RAM',  'GTE', 90.0, 'CRITICAL', 15, 180, TRUE),
    ('Edge CPU Overload',     (SELECT id FROM servers WHERE name = 'docker-edge-01'),    (SELECT id FROM app_users WHERE username = 'operator'), 'CPU',  'GT',  80.0, 'CRITICAL',  5,  60, TRUE),
    ('Edge High Temperature', (SELECT id FROM servers WHERE name = 'docker-edge-01'),    (SELECT id FROM app_users WHERE username = 'operator'), 'TEMP', 'GT',  75.0, 'HIGH',     10, 120, TRUE),
    ('NAS Disk Nearly Full',  (SELECT id FROM servers WHERE name = 'nas-truenas-01'),    (SELECT id FROM app_users WHERE username = 'admin'),    'DISK', 'GTE', 88.0, 'MEDIUM',   30, 600, TRUE);

-- 8. Sample Incidents (OPEN, ACKNOWLEDGED, RESOLVED)
INSERT INTO incidents (server_id, rule_id, container_id, acknowledged_by, resolved_by, status, severity, triggered_value, message, resolution_note, created_at, acknowledged_at, resolved_at) VALUES
    (
        (SELECT id FROM servers WHERE name = 'docker-edge-01'),
        (SELECT id FROM alert_rules WHERE name = 'Edge CPU Overload'),
        NULL, NULL, NULL,
        'OPEN', 'CRITICAL', 93.4,
        'CPU usage exceeded 80.0% (measured: 93.4%)',
        NULL,
        NOW() - INTERVAL '12 minutes', NULL, NULL
    ),
    (
        (SELECT id FROM servers WHERE name = 'docker-edge-01'),
        NULL,
        (SELECT id FROM service_containers WHERE name = 'worker-sync'),
        (SELECT id FROM app_users WHERE username = 'operator'),
        NULL,
        'ACKNOWLEDGED', 'HIGH', NULL,
        'Container worker-sync entered CRASHED state (exit code 137)',
        NULL,
        NOW() - INTERVAL '35 minutes', NOW() - INTERVAL '28 minutes', NULL
    ),
    (
        (SELECT id FROM servers WHERE name = 'db-timescale-01'),
        (SELECT id FROM alert_rules WHERE name = 'DB RAM Critical'),
        NULL,
        (SELECT id FROM app_users WHERE username = 'admin'),
        (SELECT id FROM app_users WHERE username = 'admin'),
        'RESOLVED', 'CRITICAL', 91.8,
        'RAM usage reached 91.8% during nightly vacuum',
        'Adjusted shared_buffers and scheduled autovacuum window',
        NOW() - INTERVAL '6 hours', NOW() - INTERVAL '5 hours 50 minutes', NOW() - INTERVAL '5 hours 25 minutes'
    );

-- 9. Historical Time-Series Metrics (last 24 hours, every 5 minutes)
INSERT INTO metric_logs (time, server_id, cpu_usage, ram_usage, disk_usage, temperature)
SELECT
    ts AS time,
    s.id AS server_id,
    ROUND(LEAST(99.5, GREATEST(5.0,
        (CASE s.name WHEN 'docker-edge-01' THEN 72.0 WHEN 'db-timescale-01' THEN 48.0 WHEN 'proxmox-core-01' THEN 38.0 ELSE 22.0 END)
        + 14.0 * SIN(EXTRACT(EPOCH FROM ts) / 1800.0 + s.id)
        + (RANDOM() * 8.0 - 4.0)
    ))::NUMERIC, 2)::DOUBLE PRECISION,
    ROUND(LEAST(98.0, GREATEST(15.0,
        (CASE s.name WHEN 'db-timescale-01' THEN 71.0 WHEN 'proxmox-core-01' THEN 58.0 WHEN 'docker-edge-01' THEN 64.0 ELSE 40.0 END)
        + 6.0 * COS(EXTRACT(EPOCH FROM ts) / 3600.0 + s.id)
        + (RANDOM() * 4.0 - 2.0)
    ))::NUMERIC, 2)::DOUBLE PRECISION,
    ROUND(LEAST(95.0, GREATEST(10.0,
        (CASE s.name WHEN 'nas-truenas-01' THEN 79.0 WHEN 'db-timescale-01' THEN 62.0 ELSE 44.0 END)
        + (RANDOM() * 0.6)
    ))::NUMERIC, 2)::DOUBLE PRECISION,
    ROUND(LEAST(92.0, GREATEST(28.0,
        (CASE s.name WHEN 'docker-edge-01' THEN 69.0 WHEN 'db-timescale-01' THEN 54.0 ELSE 45.0 END)
        + 5.0 * SIN(EXTRACT(EPOCH FROM ts) / 2400.0 + s.id)
        + (RANDOM() * 3.0 - 1.5)
    ))::NUMERIC, 2)::DOUBLE PRECISION
FROM servers s
CROSS JOIN generate_series(
    NOW() - INTERVAL '24 hours',
    NOW(),
    INTERVAL '5 minutes'
) AS ts
WHERE s.status <> 'MAINTENANCE';