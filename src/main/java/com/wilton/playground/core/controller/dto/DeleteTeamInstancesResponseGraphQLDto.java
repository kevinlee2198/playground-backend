package com.wilton.playground.core.controller.dto;

import java.util.List;

public class DeleteTeamInstancesResponseGraphQLDto {
    private List<TeamInstanceGraphQLDto> teamInstances;

    public List<TeamInstanceGraphQLDto> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(List<TeamInstanceGraphQLDto> teamInstances) {
        this.teamInstances = teamInstances;
    }
}
