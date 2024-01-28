package com.wilton.playground.api.graphql.statistic.dto;

import java.util.List;

public class GameIdsAndPlayerIdsInput {
    private List<Long> gameIds;
    private List<Long> playerIds;

    public List<Long> gameIds() {
        return gameIds;
    }

    public void setGameIds(List<Long> gameIds) {
        this.gameIds = gameIds;
    }

    public List<Long> playerIds() {
        return playerIds;
    }

    public void setPlayerIds(List<Long> playerIds) {
        this.playerIds = playerIds;
    }
}
