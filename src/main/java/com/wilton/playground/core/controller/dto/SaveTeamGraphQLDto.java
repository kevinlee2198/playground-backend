package com.wilton.playground.core.controller.dto;

import java.util.List;

public class SaveTeamGraphQLDto {
    private Long gameId;
    private List<TeamGraphQLDto> teams;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public List<TeamGraphQLDto> getTeams() {
        return teams;
    }

    public void setTeams(List<TeamGraphQLDto> teams) {
        this.teams = teams;
    }
}
