package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public class SaveFootballOffensiveStatsBulkResponseGraphQLDto {
    private List<FootballOffensiveStatsGraphQLDto> offensiveStats;

    public List<FootballOffensiveStatsGraphQLDto> getOffensiveStats() {
        return offensiveStats;
    }

    public void setOffensiveStats(List<FootballOffensiveStatsGraphQLDto> offensiveStats) {
        this.offensiveStats = offensiveStats;
    }
}
