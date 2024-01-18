package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.common.game.GameStateConstants.GameState;
import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.List;

public class GameGraphQLDto {
    private Long id;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private GameState gameState;
    private List<TeamInstanceGraphQLDto> teamInstances;
    private List<LivestreamGraphQLDto> livestreams;

    public GameGraphQLDto() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public GameState getGameState() {
        return gameState;
    }

    public void setGameState(GameState gameState) {
        this.gameState = gameState;
    }

    public List<TeamInstanceGraphQLDto> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(List<TeamInstanceGraphQLDto> teamInstances) {
        this.teamInstances = teamInstances;
    }

    public List<LivestreamGraphQLDto> getLivestreams() {
        return livestreams;
    }

    public void setLivestreams(List<LivestreamGraphQLDto> livestreams) {
        this.livestreams = livestreams;
    }
}
