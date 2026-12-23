package com.tomatolive.auth.service;

import com.tomatolive.auth.model.Restaurant;
import com.tomatolive.auth.model.Rider;
import com.tomatolive.auth.model.Role;
import com.tomatolive.auth.model.User;
import com.tomatolive.auth.repository.UserRepository;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.GeoPoint;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final UserRepository users;
    private final EntityManager entityManager;

    AccountService(UserRepository users, EntityManager entityManager) {
        this.users = users;
        this.entityManager = entityManager;
    }

    @Transactional
    public User createUser(Role role, String name, String email, String passwordHash) {
        try {
            return users.saveAndFlush(new User(role, name, email, passwordHash));
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "This email is already registered");
        }
    }

    @Transactional
    public User createRestaurant(String name, String email, String passwordHash, GeoPoint location) {
        User user = createUser(Role.RESTAURANT, name, email, passwordHash);
        entityManager.persist(new Restaurant(user.getId(), location));
        return user;
    }

    @Transactional
    public User createRider(String name, String email, String passwordHash, int capacity) {
        User user = createUser(Role.RIDER, name, email, passwordHash);
        entityManager.persist(new Rider(user.getId(), capacity));
        return user;
    }

    @Transactional
    public EvalActors createEvalActors(int riders, int restaurants, int customers, GeoPoint near, int riderCapacity) {
        EvalActors actors = new EvalActors(
                tokenOnlyUsers(Role.RIDER, riders),
                tokenOnlyUsers(Role.RESTAURANT, restaurants),
                tokenOnlyUsers(Role.CUSTOMER, customers));
        entityManager.flush();
        actors.riders().forEach(u -> entityManager.persist(new Rider(u.getId(), riderCapacity)));
        actors.restaurants().forEach(u -> entityManager.persist(new Restaurant(u.getId(), near.randomPointWithin(2))));
        return actors;
    }

    private List<User> tokenOnlyUsers(Role role, int count) {
        return users.saveAll(IntStream.rangeClosed(1, count)
                .mapToObj(i -> new User(role, "Eval " + role.name().toLowerCase() + " " + i, null, null))
                .toList());
    }

    public record EvalActors(List<User> riders, List<User> restaurants, List<User> customers) {
    }
}
