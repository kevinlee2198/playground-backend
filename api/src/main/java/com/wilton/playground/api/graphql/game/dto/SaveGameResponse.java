package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.List;

public class SaveGameResponse {
    private Long id;
    private Instant startDate;
    private SportType sportType;
    private GameStateConstants.GameState gameState;
    private List<SaveTeamInstanceResponse> teamInstances;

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

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameStateConstants.GameState getGameState() {
        return gameState;
    }

    public void setGameState(GameStateConstants.GameState gameState) {
        this.gameState = gameState;
    }

    public List<SaveTeamInstanceResponse> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(List<SaveTeamInstanceResponse> teamInstances) {
        this.teamInstances = teamInstances;
    }
}
