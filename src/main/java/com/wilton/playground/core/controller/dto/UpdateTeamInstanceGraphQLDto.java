package com.wilton.playground.core.controller.dto;

import java.util.List;

public class UpdateTeamInstanceGraphQLDto {
    private List<TeamInstanceGraphQLDto> teamInstances;

    public List<TeamInstanceGraphQLDto> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(List<TeamInstanceGraphQLDto> teamInstances) {
        this.teamInstances = teamInstances;
    }
}
