package com.tomatolive.auth.service;

import com.tomatolive.auth.model.Role;
import com.tomatolive.auth.model.User;
import com.tomatolive.auth.repository.UserRepository;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.GeoPoint;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final AccountService accounts;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final String unusedHash;

    AuthService(AccountService accounts, UserRepository users, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.users = users;
        this.passwords = passwords;
        this.unusedHash = passwords.encode("no account has this password");
    }

    public User registerCustomer(String name, String email, String password) {
        return accounts.createUser(Role.CUSTOMER, name, normalize(email), hash(password));
    }

    public User createRestaurant(String name, String email, String password, GeoPoint location) {
        return accounts.createRestaurant(name, normalize(email), hash(password), location);
    }

    public User createRider(String name, String email, String password, int capacity) {
        return accounts.createRider(name, normalize(email), hash(password), capacity);
    }

    void createAdminIfMissing(String email, String password) {
        if (!users.existsByEmail(normalize(email))) {
            accounts.createUser(Role.ADMIN, "Admin", normalize(email), hash(password));
        }
    }

    public User login(String email, String password) {
        Optional<User> user = users.findByEmail(normalize(email));
        boolean matches = passwords.matches(password, user.map(User::getPasswordHash).orElse(unusedHash));
        return user.filter(u -> matches).orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Email or password is wrong"));
    }

    private String hash(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw ApiException.invalidField("password", "must be at most 72 bytes");
        }
        return passwords.encode(password);
    }

    private static String normalize(String email) {
        return email.toLowerCase(Locale.ROOT);
    }
}
