package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.GameStateConstants.GameState;
import com.wilton.playground.common.core.SportType;
import java.time.Instant;

public class QueryGameRequest {
    private Long playerId;
    private Instant startAfter;
    private Instant endBefore;
    private SportType sportType;
    private GameState gameState;

    public Long getPlayerId() {
        return playerId;
    }

    public void setPlayerId(Long playerId) {
        this.playerId = playerId;
    }

    public Instant getStartAfter() {
        return startAfter;
    }

    public void setStartAfter(Instant startAfter) {
        this.startAfter = startAfter;
    }

    public Instant getEndBefore() {
        return endBefore;
    }

    public void setEndBefore(Instant endBefore) {
        this.endBefore = endBefore;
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
}
