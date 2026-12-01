package sk.upjs.ics.metrix.servers;

import lombok.Data;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.tags.Tag;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Data
public class Server {
    private Long id;
    private String name;
    private String ipAddress;
    private String os;
    private int cpuCores;
    private int totalRamGb;
    private int totalDiskGb;
    private ServerStatus status;
    private boolean pollingEnabled;
    private Location location;
    private Set<Tag> tags = new HashSet<>();
    private Instant createdAt;
    private Instant updatedAt;

    public static Server fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static Server fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var server = new Server();
        server.setId(id);
        server.setName(rs.getString(aliasPrefix + "name"));
        server.setIpAddress(rs.getString(aliasPrefix + "ip_address"));
        server.setOs(rs.getString(aliasPrefix + "os"));
        server.setCpuCores(rs.getInt(aliasPrefix + "cpu_cores"));
        server.setTotalRamGb(rs.getInt(aliasPrefix + "total_ram_gb"));
        server.setTotalDiskGb(rs.getInt(aliasPrefix + "total_disk_gb"));

        String rawStatus = rs.getString(aliasPrefix + "status");
        server.setStatus(rawStatus != null ? ServerStatus.valueOf(rawStatus) : ServerStatus.OFFLINE);

        server.setPollingEnabled(rs.getBoolean(aliasPrefix + "polling_enabled"));
        server.setLocation(null);
        server.setTags(new HashSet<>());

        Timestamp createdTs = rs.getTimestamp(aliasPrefix + "created_at");
        server.setCreatedAt(createdTs != null ? createdTs.toInstant() : null);

        Timestamp updatedTs = rs.getTimestamp(aliasPrefix + "updated_at");
        server.setUpdatedAt(updatedTs != null ? updatedTs.toInstant() : null);

        return server;
    }
}