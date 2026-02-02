package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.geo.Location;
import java.time.Instant;

public class CreateGameRequest {
    private Instant startDate;
    private SportType sportType;
    private GameMetadataRequest metadata;
    private Location location;

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameMetadataRequest getMetadata() {
        return metadata;
    }

    public void setMetadata(GameMetadataRequest metadata) {
        this.metadata = metadata;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }
}
