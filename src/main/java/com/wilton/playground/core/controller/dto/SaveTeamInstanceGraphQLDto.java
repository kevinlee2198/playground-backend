package com.wilton.playground.core.controller.dto;

import java.util.List;

public class SaveTeamInstanceGraphQLDto {
    private Long gameId;
    private List<TeamInstancesGraphQLDto> teamInstances;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public List<TeamInstancesGraphQLDto> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(List<TeamInstancesGraphQLDto> teamInstances) {
        this.teamInstances = teamInstances;
    }
}
