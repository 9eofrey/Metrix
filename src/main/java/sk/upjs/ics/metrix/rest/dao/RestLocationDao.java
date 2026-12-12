package sk.upjs.ics.metrix.rest.dao;

import com.fasterxml.jackson.core.type.TypeReference;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.locations.LocationDao;
import sk.upjs.ics.metrix.rest.common.RestClient;

import java.util.List;
import java.util.Objects;

public class RestLocationDao implements LocationDao {

    private final RestClient client;

    public RestLocationDao(RestClient client) {
        this.client = Objects.requireNonNull(client, "client cannot be null");
    }

    @Override
    public List<Location> findAll() {
        return client.get("/api/locations", new TypeReference<>() {});
    }

    @Override
    public Location findById(Long id) {
        if (id == null) {
            throw new BadRequestException("Location id cannot be null");
        }
        return client.get("/api/locations/" + id, Location.class);
    }

    @Override
    public Location create(Location location) {
        if (location == null) {
            throw new BadRequestException("Location cannot be null");
        }
        return client.post("/api/locations", location, Location.class);
    }

    @Override
    public Location update(Location location) {
        if (location == null || location.getId() == null) {
            throw new BadRequestException("Location and id cannot be null");
        }
        return client.put("/api/locations/" + location.getId(), location, Location.class);
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BadRequestException("Location id cannot be null");
        }
        client.delete("/api/locations/" + id);
    }
}
