package sk.upjs.ics.metrix.security;

import org.springframework.security.crypto.bcrypt.BCrypt;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.users.AppUser;
import sk.upjs.ics.metrix.users.UserRole;

import java.util.Scanner;

public class InitAdminGenerator {

    public static void main(String[] args) {
        try (var scanner = new Scanner(System.in)) {
            System.out.println("=== MetriX Admin Account Generator ===");
            System.out.print("Username: ");
            String username = scanner.nextLine().trim();
            System.out.print("Email: ");
            String email = scanner.nextLine().trim();
            System.out.print("Password (min 8 chars): ");
            String password = scanner.nextLine();

            if (password.length() < 8) {
                throw new IllegalArgumentException("Password must be at least 8 characters long.");
            }

            String hash = BCrypt.hashpw(password, BCrypt.gensalt(10));

            var admin = new AppUser();
            admin.setUsername(username);
            admin.setEmail(email);
            admin.setRole(UserRole.ADMIN);
            admin.setActive(true);

            AppUser created = Factory.INSTANCE.getAppUserDao().create(admin, hash);
            System.out.printf("Admin account created successfully (id=%d, role=%s)%n",
                    created.getId(), created.getRole());
        } finally {
            Factory.INSTANCE.shutdown();
        }
    }
}