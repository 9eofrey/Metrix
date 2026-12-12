package sk.upjs.ics.metrix.tags;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import java.util.List;
import java.util.regex.Pattern;

public class PostgresTagDao implements TagDao {

    private static final String DEFAULT_COLOR = "#3B82F6";
    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final JdbcOperations jdbc;

    private final RowMapper<Tag> rowMapper = (rs, rowNum) -> Tag.fromResultSet(rs);

    public PostgresTagDao(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Tag> findAll() {
        String sql = "SELECT id, name, color_hex FROM tags ORDER BY name ASC";
        return jdbc.query(sql, rowMapper);
    }

    @Override
    public Tag findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Tag id cannot be null");
        }
        String sql = "SELECT id, name, color_hex FROM tags WHERE id = ?";
        List<Tag> results = jdbc.query(sql, rowMapper, id);
        if (results.isEmpty()) {
            throw new NotFoundException("Tag with id " + id + " not found");
        }
        return results.get(0);
    }

    @Override
    public Tag create(Tag tag) {
        if (tag == null) {
            throw new BadRequestException("Tag cannot be null");
        }
        if (tag.getId() != null) {
            throw new BadRequestException("New tag id must be null");
        }
        String name = validateName(tag.getName());
        String colorHex = normalizeAndValidateColor(tag.getColorHex());

        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        "INSERT INTO tags (name, color_hex) VALUES (?, ?)",
                        new String[]{"id"}
                );
                ps.setString(1, name);
                ps.setString(2, colorHex);
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Tag with name '" + name + "' already exists");
        }

        long id = keyHolder.getKey().longValue();
        return findById(id);
    }

    @Override
    public Tag update(Tag tag) {
        if (tag == null || tag.getId() == null) {
            throw new BadRequestException("Tag and tag id cannot be null");
        }
        String name = validateName(tag.getName());
        String colorHex = normalizeAndValidateColor(tag.getColorHex());

        int affected;
        try {
            affected = jdbc.update(
                    "UPDATE tags SET name = ?, color_hex = ? WHERE id = ?",
                    name,
                    colorHex,
                    tag.getId()
            );
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Tag with name '" + name + "' already exists");
        }

        if (affected == 0) {
            throw new NotFoundException("Tag with id " + tag.getId() + " not found");
        }
        return findById(tag.getId());
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Tag id cannot be null");
        }
        jdbc.update("DELETE FROM tags WHERE id = ?", id);
    }

    private String validateName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BadRequestException("Tag name cannot be blank");
        }
        return rawName.trim();
    }

    private String normalizeAndValidateColor(String rawColor) {
        String color = (rawColor == null || rawColor.isBlank()) ? DEFAULT_COLOR : rawColor.trim();
        if (!HEX_COLOR_PATTERN.matcher(color).matches()) {
            throw new BadRequestException("Tag color must be a valid hex code (e.g. #3B82F6)");
        }
        return color.toUpperCase();
    }
}