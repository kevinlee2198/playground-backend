package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;

public abstract class AbstractStatisticGraphQLDto {
    private Long id;
    private GameAthleteGraphQLDto athlete;
    private Long gameId;
    private Long version;
    private boolean linkGranted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public GameAthleteGraphQLDto getAthlete() {
        return athlete;
    }

    public void setAthlete(GameAthleteGraphQLDto athlete) {
        this.athlete = athlete;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public boolean isLinkGranted() {
        return linkGranted;
    }

    public void setLinkGranted(boolean linkGranted) {
        this.linkGranted = linkGranted;
    }
}
