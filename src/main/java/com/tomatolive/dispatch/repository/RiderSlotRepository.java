package com.tomatolive.dispatch.repository;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RiderSlotRepository {

    private final JdbcClient jdbc;

    RiderSlotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Set<UUID> withFreeSlot(Collection<UUID> riders) {
        return jdbc.sql("SELECT user_id FROM riders WHERE user_id = ANY (?) AND active_load < capacity")
                .param(riders.toArray(UUID[]::new)).query(UUID.class).set();
    }

    public boolean reserve(UUID rider) {
        return jdbc.sql("""
                UPDATE riders SET active_load = active_load + 1
                WHERE user_id = ? AND active_load < capacity""")
                .param(rider).update() == 1;
    }

    public void release(UUID rider) {
        jdbc.sql("UPDATE riders SET active_load = active_load - 1 WHERE user_id = ?").param(rider).update();
    }
}
