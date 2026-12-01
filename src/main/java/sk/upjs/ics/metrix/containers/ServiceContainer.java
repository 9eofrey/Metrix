package sk.upjs.ics.metrix.containers;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

@Data
public class ServiceContainer {
    private Long id;
    private Long serverId;
    private String name;
    private String image;
    private Integer port;
    private ContainerStatus status;
    private Instant updatedAt;

    public static ServiceContainer fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static ServiceContainer fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var container = new ServiceContainer();
        container.setId(id);
        container.setServerId(rs.getLong(aliasPrefix + "server_id"));
        container.setName(rs.getString(aliasPrefix + "name"));
        container.setImage(rs.getString(aliasPrefix + "image"));

        int portVal = rs.getInt(aliasPrefix + "port");
        container.setPort(rs.wasNull() ? null : portVal);

        String rawStatus = rs.getString(aliasPrefix + "status");
        container.setStatus(rawStatus != null ? ContainerStatus.valueOf(rawStatus) : ContainerStatus.STOPPED);

        Timestamp updatedTs = rs.getTimestamp(aliasPrefix + "updated_at");
        container.setUpdatedAt(updatedTs != null ? updatedTs.toInstant() : null);

        return container;
    }
}