package sk.upjs.ics.metrix.ui.alerts;

import sk.upjs.ics.metrix.servers.Server;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record AlertsContext(
        List<Server> servers,
        Set<Long> manageableServerIds,
        Map<Long, String> serverNamesById
) {
}