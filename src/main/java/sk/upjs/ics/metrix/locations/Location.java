package sk.upjs.ics.metrix.locations;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;

@Data
public class Location {
    private Long id;
    private String name;
    private String roomNumber;
    private String description;

    public static Location fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static Location fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var location = new Location();
        location.setId(id);
        location.setName(rs.getString(aliasPrefix + "name"));
        location.setRoomNumber(rs.getString(aliasPrefix + "room_number"));
        location.setDescription(rs.getString(aliasPrefix + "description"));
        return location;
    }
}