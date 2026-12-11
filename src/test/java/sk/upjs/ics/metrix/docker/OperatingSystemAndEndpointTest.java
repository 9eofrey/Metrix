package sk.upjs.ics.metrix.docker;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.servers.Server;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperatingSystemAndEndpointTest {

    @Test
    void detectsOperatingSystemsAccurately() {
        assertThat(OperatingSystem.detect("Linux")).isEqualTo(OperatingSystem.LINUX);
        assertThat(OperatingSystem.detect("Windows 11")).isEqualTo(OperatingSystem.WINDOWS);
        assertThat(OperatingSystem.detect("Windows Server 2022")).isEqualTo(OperatingSystem.WINDOWS);
        assertThat(OperatingSystem.detect("Mac OS X")).isEqualTo(OperatingSystem.MACOS);
        assertThat(OperatingSystem.detect("FreeBSD")).isEqualTo(OperatingSystem.OTHER);
    }

    @Test
    void selectsUnixSocketOnLinuxAndNamedPipeOnWindowsByDefault() {
        DockerEndpoint linuxDefault = DockerEndpoint.parse("", OperatingSystem.LINUX);
        assertThat(linuxDefault.transportType()).isEqualTo(DockerEndpoint.TransportType.UNIX_SOCKET);
        assertThat(linuxDefault.target()).isEqualTo("/var/run/docker.sock");

        DockerEndpoint windowsDefault = DockerEndpoint.parse("", OperatingSystem.WINDOWS);
        assertThat(windowsDefault.transportType()).isEqualTo(DockerEndpoint.TransportType.WINDOWS_NAMED_PIPE);
        assertThat(windowsDefault.target()).isEqualTo("\\\\.\\pipe\\docker_engine");
    }

    @Test
    void parsesExplicitUnixNamedPipeAndTcpEndpoints() {
        DockerEndpoint unix = DockerEndpoint.parse("unix:///run/user/1000/docker.sock", OperatingSystem.LINUX);
        assertThat(unix.transportType()).isEqualTo(DockerEndpoint.TransportType.UNIX_SOCKET);
        assertThat(unix.target()).isEqualTo("/run/user/1000/docker.sock");

        DockerEndpoint npipe = DockerEndpoint.parse("npipe:////./pipe/docker_engine", OperatingSystem.WINDOWS);
        assertThat(npipe.transportType()).isEqualTo(DockerEndpoint.TransportType.WINDOWS_NAMED_PIPE);
        assertThat(npipe.target()).isEqualTo("\\\\.\\pipe\\docker_engine");

        DockerEndpoint tcp = DockerEndpoint.parse("tcp://192.168.10.20:2375", OperatingSystem.LINUX);
        assertThat(tcp.transportType()).isEqualTo(DockerEndpoint.TransportType.TCP_HTTP);
        assertThat(tcp.target()).isEqualTo("http://192.168.10.20:2375");
    }

    @Test
    void throwsBadRequestOnUnsupportedScheme() {
        assertThatThrownBy(() -> DockerEndpoint.parse("ftp://localhost:21", OperatingSystem.LINUX))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void resolvesLocalEndpointForLocalServerAndTcpForRemoteServer() {
        var localServer = new Server();
        localServer.setIpAddress("127.0.0.1");

        DockerEndpoint localWin = DockerEndpoint.forServer(
                localServer, "", Set.of("127.0.0.1", "localhost"), 2375, OperatingSystem.WINDOWS
        );
        assertThat(localWin.transportType()).isEqualTo(DockerEndpoint.TransportType.WINDOWS_NAMED_PIPE);
        assertThat(localWin.target()).isEqualTo("\\\\.\\pipe\\docker_engine");

        var remoteServer = new Server();
        remoteServer.setIpAddress("192.168.10.20");

        DockerEndpoint remote = DockerEndpoint.forServer(
                remoteServer, "", Set.of("127.0.0.1", "localhost"), 2375, OperatingSystem.LINUX
        );
        assertThat(remote.transportType()).isEqualTo(DockerEndpoint.TransportType.TCP_HTTP);
        assertThat(remote.target()).isEqualTo("http://192.168.10.20:2375");
    }
}