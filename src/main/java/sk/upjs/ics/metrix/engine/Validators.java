package sk.upjs.ics.metrix.engine;

import sk.upjs.ics.metrix.alerts.MetricType;
import sk.upjs.ics.metrix.exceptions.BadRequestException;

import java.util.regex.Pattern;

public final class Validators {

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    );


    private static final Pattern IPV6_PATTERN = Pattern.compile(
            "^([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}$|" +
                    "^(([0-9a-fA-F]{1,4}:){0,6}[0-9a-fA-F]{1,4})?::(([0-9a-fA-F]{1,4}:){0,6}[0-9a-fA-F]{1,4})?$"
    );

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    );

    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private Validators() {
    }

    public static boolean isValidIpAddress(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        String trimmed = ip.trim();
        return IPV4_PATTERN.matcher(trimmed).matches() || IPV6_PATTERN.matcher(trimmed).matches();
    }

    public static String requireValidIpAddress(String ip) {
        if (!isValidIpAddress(ip)) {
            throw new BadRequestException("Invalid IPv4/IPv6 address: '" + ip + "'");
        }
        return ip.trim();
    }

    public static void requireValidPort(Integer port) {
        if (port != null && (port < 1 || port > 65535)) {
            throw new BadRequestException("Port must be between 1 and 65535 (got: " + port + ")");
        }
    }

    public static void requireValidThreshold(MetricType metric, double threshold) {
        if (metric == null) {
            throw new BadRequestException("Metric type cannot be null");
        }
        if (Double.isNaN(threshold) || Double.isInfinite(threshold)) {
            throw new BadRequestException("Threshold must be a finite number");
        }
        if (metric == MetricType.TEMP) {
            if (threshold < -50.0 || threshold > 150.0) {
                throw new BadRequestException("Temperature threshold must be between -50 and 150 °C");
            }
        } else {
            if (threshold < 0.0 || threshold > 100.0) {
                throw new BadRequestException(metric + " threshold must be between 0 and 100%");
            }
        }
    }

    public static String requireValidEmail(String email) {
        if (email == null || !EMAIL_PATTERN.matcher(email.trim()).matches()) {
            throw new BadRequestException("Invalid email format");
        }
        return email.trim().toLowerCase();
    }

    public static String requireValidHexColor(String colorHex) {
        if (colorHex == null || !HEX_COLOR_PATTERN.matcher(colorHex.trim()).matches()) {
            throw new BadRequestException("Color must be a valid 6-digit hex code (e.g. #3B82F6)");
        }
        return colorHex.trim().toUpperCase();
    }


    public static void requireStrongPassword(String password) {
        if (password == null || password.length() < 8) {
            throw new BadRequestException("Password must be at least 8 characters long");
        }
        boolean allSameChar = password.chars().distinct().count() == 1;
        if (allSameChar) {
            throw new BadRequestException("Password cannot consist of a single repeated character");
        }
        if (password.length() >= 15) {
            return;
        }
        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasUpper || !hasLower || !hasDigit) {
            throw new BadRequestException("Password must contain uppercase, lowercase, and a digit (or be 15+ characters)");
        }
    }
}