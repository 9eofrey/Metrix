package sk.upjs.ics.metrix.engine;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.exceptions.BadRequestException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidatorsTest {

    @Test
    void acceptsValidIpv4AndIpv6Addresses() {
        assertThat(Validators.requireValidIpAddress(" 192.168.10.1 ")).isEqualTo("192.168.10.1");
        assertThat(Validators.isValidIpAddress("0.0.0.0")).isTrue();
        assertThat(Validators.isValidIpAddress("255.255.255.255")).isTrue();
        assertThat(Validators.isValidIpAddress("::1")).isTrue();
        assertThat(Validators.isValidIpAddress("2001:db8::1")).isTrue();
        assertThat(Validators.isValidIpAddress("fe80:0:0:0:202:b3ff:fe1e:8329")).isTrue();
    }

    @Test
    void rejectsInvalidIpAddresses() {
        assertThatThrownBy(() -> Validators.requireValidIpAddress(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidIpAddress("   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidIpAddress("256.10.0.1"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidIpAddress("192.168.1"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidIpAddress("server.local"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidIpAddress("192.168.1.1:8080"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void validatesPortsAllowingNull() {
        assertThatCode(() -> Validators.requireValidPort(null)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidPort(1)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidPort(443)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidPort(65535)).doesNotThrowAnyException();

        assertThatThrownBy(() -> Validators.requireValidPort(0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidPort(-80))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidPort(65536))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void validatesThresholdsAccordingToMetricType() {
        assertThatCode(() -> Validators.requireValidThreshold(MetricType.CPU, 0.0)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidThreshold(MetricType.RAM, 95.5)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidThreshold(MetricType.DISK, 100.0)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidThreshold(MetricType.TEMP, -10.0)).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireValidThreshold(MetricType.TEMP, 120.0)).doesNotThrowAnyException();

        assertThatThrownBy(() -> Validators.requireValidThreshold(MetricType.CPU, 100.1))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidThreshold(MetricType.RAM, -1.0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidThreshold(MetricType.TEMP, 160.0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidThreshold(MetricType.CPU, Double.NaN))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void validatesEmailAndHexColor() {
        assertThat(Validators.requireValidEmail(" Admin@Metrix.Local ")).isEqualTo("admin@metrix.local");
        assertThatThrownBy(() -> Validators.requireValidEmail("not-an-email"))
                .isInstanceOf(BadRequestException.class);

        assertThat(Validators.requireValidHexColor("#ef4444")).isEqualTo("#EF4444");
        assertThatThrownBy(() -> Validators.requireValidHexColor("#FFF"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireValidHexColor("blue"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void validatesPasswordStrength() {
        assertThatCode(() -> Validators.requireStrongPassword("Admin123!Metrix")).doesNotThrowAnyException();
        assertThatCode(() -> Validators.requireStrongPassword("correct horse battery staple")).doesNotThrowAnyException();

        assertThatThrownBy(() -> Validators.requireStrongPassword("Short1A"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireStrongPassword("alllowercase1"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireStrongPassword("NoDigitsHere"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Validators.requireStrongPassword("aaaaaaaaaaaaaaaa"))
                .isInstanceOf(BadRequestException.class);
    }
}