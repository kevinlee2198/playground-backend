package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.GameStateConstants;
import com.wilton.playground.common.core.SportType;
import java.time.Instant;
import java.util.List;

public class GameGraphQLDto {
    private Long id;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private GameStateConstants.GameState gameState;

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

    public GameStateConstants.GameState getGameState() {
        return gameState;
    }

    public void setGameState(GameStateConstants.GameState gameState) {
        this.gameState = gameState;
    }
}
