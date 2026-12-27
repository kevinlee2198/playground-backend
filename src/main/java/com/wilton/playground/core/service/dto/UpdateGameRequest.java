package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameRequest {
    private Long id;
    private ArgumentValue<String> description = ArgumentValue.omitted();
    private ArgumentValue<LocalDateTime> localStart = ArgumentValue.omitted();
    private ArgumentValue<Location> location = ArgumentValue.omitted();
    private ArgumentValue<GameMetadataUpdate> metadata = ArgumentValue.omitted();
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

    public ArgumentValue<LocalDateTime> getLocalStart() {
        return localStart;
    }

    public void setLocalStart(ArgumentValue<LocalDateTime> localStart) {
        this.localStart = localStart;
    }

    public ArgumentValue<Location> getLocation() {
        return location;
    }

    public void setLocation(ArgumentValue<Location> location) {
        this.location = location;
    }

    public ArgumentValue<GameMetadataUpdate> getMetadata() {
        return metadata;
    }

    public void setMetadata(ArgumentValue<GameMetadataUpdate> metadata) {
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
