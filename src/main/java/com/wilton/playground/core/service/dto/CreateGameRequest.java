package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public class CreateGameRequest {
    private UUID requestId;
    private LocalDateTime localStart;
    private String timeZone;
    private Duration duration;
    private String description;
    private GameMetadataRequest metadata;
    private Place place;
    private GameVisibility visibility = GameVisibility.PUBLIC;
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;
    private Integer places;
    private Long seasonId;
    private GameKind kind;
    private Long groupId;
    private Long sourceSeriesId;
    private LocalDate sourceOccurrenceDate;

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public LocalDateTime getLocalStart() {
        return localStart;
    }

    public void setLocalStart(LocalDateTime localStart) {
        this.localStart = localStart;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public Duration getDuration() {
        return duration;
    }

    public void setDuration(Duration duration) {
        this.duration = duration;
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

    public Place getPlace() {
        return place;
    }

    public void setPlace(Place place) {
        this.place = place;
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

    public Integer getPlaces() {
        return places;
    }

    public void setPlaces(Integer places) {
        this.places = places;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public GameKind getKind() {
        return kind;
    }

    public void setKind(GameKind kind) {
        this.kind = kind;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public Long getSourceSeriesId() {
        return sourceSeriesId;
    }

    public void setSourceSeriesId(Long sourceSeriesId) {
        this.sourceSeriesId = sourceSeriesId;
    }

    public LocalDate getSourceOccurrenceDate() {
        return sourceOccurrenceDate;
    }

    public void setSourceOccurrenceDate(LocalDate sourceOccurrenceDate) {
        this.sourceOccurrenceDate = sourceOccurrenceDate;
    }
}
