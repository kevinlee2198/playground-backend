package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.Instant;

public class CreateGameRequest {
    private Instant startDate;
    private SportType sportType;
    private String description;
    private GameMetadataRequest metadata;
    private Location location;
    private GameVisibility visibility = GameVisibility.PUBLIC;
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;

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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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

    public GameVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GameVisibility visibility) {
        this.visibility = visibility;
    }

    public StatEntryMode getStatEntryMode() {
        return statEntryMode;
    }

    public void setStatEntryMode(StatEntryMode statEntryMode) {
        this.statEntryMode = statEntryMode;
    }
}
