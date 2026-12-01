package sk.upjs.ics.metrix.tags;

import lombok.Data;

import java.sql.ResultSet;
import java.sql.SQLException;

@Data
public class Tag {
    private Long id;
    private String name;
    private String colorHex;

    public static Tag fromResultSet(ResultSet rs) throws SQLException {
        return fromResultSet(rs, "");
    }

    public static Tag fromResultSet(ResultSet rs, String aliasPrefix) throws SQLException {
        long id = rs.getLong(aliasPrefix + "id");
        if (rs.wasNull()) {
            return null;
        }

        var tag = new Tag();
        tag.setId(id);
        tag.setName(rs.getString(aliasPrefix + "name"));
        tag.setColorHex(rs.getString(aliasPrefix + "color_hex"));
        return tag;
    }
}