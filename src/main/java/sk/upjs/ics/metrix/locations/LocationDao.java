package sk.upjs.ics.metrix.locations;

import java.util.List;

public interface LocationDao {

    List<Location> findAll();

    Location findById(Long id);

    Location create(Location location);

    Location update(Location location);

    void delete(Long id);
}