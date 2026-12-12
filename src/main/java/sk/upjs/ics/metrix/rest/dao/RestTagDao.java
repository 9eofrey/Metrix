package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.rest.common.RestClient;
import sk.upjs.ics.metrix.tags.Tag;
import sk.upjs.ics.metrix.tags.TagDao;

import java.util.List;
import java.util.Objects;

public class RestTagDao implements TagDao {

    private final RestClient client;

    public RestTagDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<Tag> findAll() {
        return client.get("/api/tags", new TypeReference<>() {});
    }

    @Override
    public Tag findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Tag id cannot be null");
        }
        return client.get("/api/tags/" + id, Tag.class);
    }

    @Override
    public Tag create(Tag tag) {
        if (tag == null) {
            throw new BadRequestException("Tag cannot be null");
        }
        return client.post("/api/tags", tag, Tag.class);
    }

    @Override
    public Tag update(Tag tag) {
        if (tag == null || tag.getId() == null) {
            throw new BadRequestException("Tag and tag id cannot be null");
        }
        return client.put("/api/tags/" + tag.getId(), tag, Tag.class);
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Tag id cannot be null");
        }
        client.delete("/api/tags/" + id);
    }
}
