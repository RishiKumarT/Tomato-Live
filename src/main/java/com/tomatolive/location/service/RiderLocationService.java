package com.tomatolive.location.service;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.GeoPoint;
import com.tomatolive.location.config.LocationProperties;
import com.tomatolive.location.dto.LocationPing;
import com.tomatolive.location.dto.NearbyRider;
import com.tomatolive.location.dto.RiderPosition;
import com.tomatolive.location.repository.RiderLocationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class RiderLocationService {

    private static final Duration MAX_CLOCK_LEAD = Duration.ofMinutes(5);
    private static final double START_RADIUS_KM = 2;

    private final RiderLocationRepository locations;
    private final LocationProperties properties;

    RiderLocationService(RiderLocationRepository locations, LocationProperties properties) {
        this.locations = locations;
        this.properties = properties;
    }

    public boolean ping(UUID rider, LocationPing ping) {
        if (ping.recordedAt() != null && ping.recordedAt().isAfter(Instant.now().plus(MAX_CLOCK_LEAD))) {
            throw ApiException.invalidField("recorded_at", "is in the future");
        }
        return locations.record(rider, ping.lat(), ping.lng(), ping.recordedAt());
    }

    public List<NearbyRider> nearestOnline(GeoPoint center, double radiusKm, int limit) {
        return locations.nearest(center, radiusKm, properties.onlineWindow(), limit);
    }

    public Set<UUID> silentFor(Duration silence, Set<UUID> riders) {
        return locations.silentFor(silence, riders);
    }

    public Map<UUID, RiderPosition> positions(Set<UUID> riders) {
        return locations.positions(riders);
    }

    public void placeNear(List<UUID> riders, GeoPoint near) {
        for (UUID rider : riders) {
            GeoPoint start = near.randomPointWithin(START_RADIUS_KM);
            locations.record(rider, start.lat(), start.lng(), null);
        }
    }

    @Scheduled(fixedDelayString = "${app.location.forget-interval}")
    void forgetSilentRiders() {
        locations.forgetSilentFor(properties.forgetAfter());
    }
}
