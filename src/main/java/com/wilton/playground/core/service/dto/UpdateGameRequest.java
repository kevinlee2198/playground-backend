package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameRequest {
    private Long id;
    private ArgumentValue<String> description = ArgumentValue.omitted();
    private ArgumentValue<LocalDateTime> localStart = ArgumentValue.omitted();
    private ArgumentValue<Place> place = ArgumentValue.omitted();
    private ArgumentValue<String> court = ArgumentValue.omitted();
    private ArgumentValue<GameMetadataUpdate> metadata = ArgumentValue.omitted();
    private ArgumentValue<GameVisibility> visibility = ArgumentValue.omitted();
    private ArgumentValue<StatEntryMode> statEntryMode = ArgumentValue.omitted();
    private ArgumentValue<Integer> places = ArgumentValue.omitted();
    private ArgumentValue<GameKind> kind = ArgumentValue.omitted();
    private ArgumentValue<Long> groupId = ArgumentValue.omitted();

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

    public ArgumentValue<Place> getPlace() {
        return place;
    }

    public void setPlace(ArgumentValue<Place> place) {
        this.place = place;
    }

    public ArgumentValue<String> getCourt() {
        return court;
    }

    public void setCourt(ArgumentValue<String> court) {
        this.court = court;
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

    public ArgumentValue<Integer> getPlaces() {
        return places;
    }

    public void setPlaces(ArgumentValue<Integer> places) {
        this.places = places;
    }

    public ArgumentValue<GameKind> getKind() {
        return kind;
    }

    public void setKind(ArgumentValue<GameKind> kind) {
        this.kind = kind;
    }

    public ArgumentValue<Long> getGroupId() {
        return groupId;
    }

    public void setGroupId(ArgumentValue<Long> groupId) {
        this.groupId = groupId;
    }
}
