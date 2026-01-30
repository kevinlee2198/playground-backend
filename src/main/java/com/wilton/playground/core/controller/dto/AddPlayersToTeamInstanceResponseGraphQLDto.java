package com.wilton.playground.core.controller.dto;

public class AddPlayersToTeamInstanceResponseGraphQLDto {
    private TeamInstanceGraphQLDto teamInstance;

    public TeamInstanceGraphQLDto getTeamInstance() {
        return teamInstance;
    }

    public void setTeamInstance(TeamInstanceGraphQLDto teamInstance) {
        this.teamInstance = teamInstance;
    }
}
