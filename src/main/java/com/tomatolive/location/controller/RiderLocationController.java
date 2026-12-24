package com.tomatolive.location.controller;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.GeoPoint;
import com.tomatolive.location.dto.LocationPing;
import com.tomatolive.location.dto.NearbyRider;
import com.tomatolive.location.dto.PingResponse;
import com.tomatolive.location.service.RiderLocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Rider locations")
@RestController
class RiderLocationController {

    private static final double MAX_RADIUS_KM = 50;
    private static final int MAX_NEARBY = 100;

    private final RiderLocationService locations;

    RiderLocationController(RiderLocationService locations) {
        this.locations = locations;
    }

    @Operation(summary = "Send the rider's position (that rider, every 5 seconds)",
            description = "recorded_at is optional. A ping older than the last one is ignored and returns "
                    + "accepted=false. A rider silent for 60 seconds is offline.")
    @PostMapping("/api/riders/{id}/location")
    PingResponse ping(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody LocationPing ping) {
        if (!Actor.from(jwt).id().equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "This is not your rider id");
        }
        return new PingResponse(locations.ping(id, ping));
    }

    @Operation(summary = "List online riders near a point, nearest first (admin)")
    @GetMapping("/api/ops/riders/nearby")
    List<NearbyRider> nearby(@RequestParam double lat, @RequestParam double lng,
            @RequestParam(name = "radius_km", defaultValue = "5") double radiusKm) {
        if (!(Math.abs(lat) <= 90 && Math.abs(lng) <= 180 && radiusKm > 0 && radiusKm <= MAX_RADIUS_KM)) {
            throw ApiException.invalidField("lat, lng, radius_km", "must be a valid point and at most 50 km");
        }
        return locations.nearestOnline(new GeoPoint(lat, lng), radiusKm, MAX_NEARBY);
    }
}
