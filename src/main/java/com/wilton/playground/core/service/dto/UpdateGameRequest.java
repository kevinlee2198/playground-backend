package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameRequest {
    private Long id;
    private ArgumentValue<String> description = ArgumentValue.omitted();
    private ArgumentValue<Instant> startDate = ArgumentValue.omitted();
    private ArgumentValue<Instant> endDate = ArgumentValue.omitted();
    private ArgumentValue<Location> location = ArgumentValue.omitted();
    private ArgumentValue<GameMetadataRequest> metadata = ArgumentValue.omitted();
    private ArgumentValue<GameVisibility> visibility = ArgumentValue.omitted();
    private ArgumentValue<StatEntryMode> statEntryMode = ArgumentValue.omitted();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<String> getDescription() {
        return description;
    }

    public void setDescription(ArgumentValue<String> description) {
        this.description = description;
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

    public ArgumentValue<GameVisibility> getVisibility() {
        return visibility;
    }

    public void setVisibility(ArgumentValue<GameVisibility> visibility) {
        this.visibility = visibility;
    }

    public ArgumentValue<StatEntryMode> getStatEntryMode() {
        return statEntryMode;
    }

    public void setStatEntryMode(ArgumentValue<StatEntryMode> statEntryMode) {
        this.statEntryMode = statEntryMode;
    }
}
