package sk.upjs.ics.metrix.docker;

import java.io.IOException;
import java.time.Duration;

public interface DockerTransport {
    DockerHttpResponse get(DockerEndpoint endpoint, String pathAndQuery, Duration timeout) throws IOException;
}