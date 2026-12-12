package sk.upjs.ics.metrix.ui.settings;

import sk.upjs.ics.metrix.servers.Server;
import sk.upjs.ics.metrix.users.AccessLevel;

public record ServerAccessEntry(
        Server server,
        AccessLevel accessLevel
) {
}