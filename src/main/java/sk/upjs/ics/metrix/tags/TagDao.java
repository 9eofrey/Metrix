package sk.upjs.ics.metrix.tags;

import java.util.List;

public interface TagDao {

    List<Tag> findAll();

    Tag findById(Long id);

    Tag create(Tag tag);

    Tag update(Tag tag);

    void delete(Long id);
}