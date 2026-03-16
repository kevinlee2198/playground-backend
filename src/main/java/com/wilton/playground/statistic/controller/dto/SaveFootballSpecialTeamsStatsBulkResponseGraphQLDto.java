package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public class SaveFootballSpecialTeamsStatsBulkResponseGraphQLDto {
    private List<FootballSpecialTeamsStatsGraphQLDto> specialTeamsStats;

    public List<FootballSpecialTeamsStatsGraphQLDto> getSpecialTeamsStats() {
        return specialTeamsStats;
    }

    public void setSpecialTeamsStats(List<FootballSpecialTeamsStatsGraphQLDto> specialTeamsStats) {
        this.specialTeamsStats = specialTeamsStats;
    }
}
