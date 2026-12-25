package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public class CreateGameRequest {
    private UUID requestId;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private String description;
    private GameMetadataRequest metadata;
    private Location location;
    private GameVisibility visibility = GameVisibility.PUBLIC;
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;
    private Long leagueId;
    private Long seasonId;
    private Long groupId;
    private Long sourceSeriesId;
    private LocalDate sourceOccurrenceDate;

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public void setEndDate(Instant endDate) {
        this.endDate = endDate;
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

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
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
