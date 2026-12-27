package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class GameSeriesGraphQLDto {
    private Long id;
    private Long groupId;
    private String name;
    private String rrule;
    private LocalDateTime dtstart;
    private Integer durationMinutes;
    private String locationName;
    private CoordinatesGraphQLDto locationCoordinates;
    private SportType sportType;
    private GameMetadataRequest gameDefaults;
    private List<LocalDate> skipDates;
    private Integer maxParticipants;
    private GameSeriesStatus status;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRrule() {
        return rrule;
    }

    public void setRrule(String rrule) {
        this.rrule = rrule;
    }

    public LocalDateTime getDtstart() {
        return dtstart;
    }

    public void setDtstart(LocalDateTime dtstart) {
        this.dtstart = dtstart;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public String getLocationName() {
        return locationName;
    }

    public void setLocationName(String locationName) {
        this.locationName = locationName;
    }

    public CoordinatesGraphQLDto getLocationCoordinates() {
        return locationCoordinates;
    }

    public void setLocationCoordinates(CoordinatesGraphQLDto locationCoordinates) {
        this.locationCoordinates = locationCoordinates;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameMetadataRequest getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(GameMetadataRequest gameDefaults) {
        this.gameDefaults = gameDefaults;
    }

    public List<LocalDate> getSkipDates() {
        return skipDates;
    }

    public void setSkipDates(List<LocalDate> skipDates) {
        this.skipDates = skipDates;
    }

    public Integer getMaxParticipants() {
        return maxParticipants;
    }

    public void setMaxParticipants(Integer maxParticipants) {
        this.maxParticipants = maxParticipants;
    }

    public GameSeriesStatus getStatus() {
        return status;
    }

    public void setStatus(GameSeriesStatus status) {
        this.status = status;
    }
}
