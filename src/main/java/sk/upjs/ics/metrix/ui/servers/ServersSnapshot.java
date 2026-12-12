package sk.upjs.ics.metrix.ui.servers;

import sk.upjs.ics.metrix.locations.Location;
import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.tags.Tag;

import java.util.List;
import java.util.Set;

public record ServersSnapshot(
        List<Server> servers,
        List<Location> locations,
        List<Tag> tags,
        Set<Long> manageableServerIds
) {
}