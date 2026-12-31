package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

public class LeagueTeamGraphQLDto {
    private Long id;
    private Long seasonId;
    private Long divisionId;
    private String name;
    private String color;
    private Long captainUserId;
    private Instant archivedAt;
    private Long version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public Long getDivisionId() {
        return divisionId;
    }

    public void setDivisionId(Long divisionId) {
        this.divisionId = divisionId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public Long getCaptainUserId() {
        return captainUserId;
    }

    public void setCaptainUserId(Long captainUserId) {
        this.captainUserId = captainUserId;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
