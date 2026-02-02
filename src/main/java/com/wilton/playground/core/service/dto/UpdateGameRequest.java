package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameRequest {
    private Long id;
    private ArgumentValue<Instant> startDate;
    private ArgumentValue<Instant> endDate;
    private ArgumentValue<Location> location;
    private ArgumentValue<GameMetadataRequest> metadata;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<Instant> getStartDate() {
        return startDate;
    }

    public void setStartDate(ArgumentValue<Instant> startDate) {
        this.startDate = startDate;
    }

    public ArgumentValue<Instant> getEndDate() {
        return endDate;
    }

    public void setEndDate(ArgumentValue<Instant> endDate) {
        this.endDate = endDate;
    }

    public ArgumentValue<Location> getLocation() {
        return location;
    }

    public void setLocation(ArgumentValue<Location> location) {
        this.location = location;
    }

    public ArgumentValue<GameMetadataRequest> getMetadata() {
        return metadata;
    }

    public void setMetadata(ArgumentValue<GameMetadataRequest> metadata) {
        this.metadata = metadata;
    }
}
