package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public class SaveFootballDefensiveStatsBulkResponseGraphQLDto {
    private List<FootballDefensiveStatsGraphQLDto> defensiveStats;

    public List<FootballDefensiveStatsGraphQLDto> getDefensiveStats() {
        return defensiveStats;
    }

    public void setDefensiveStats(List<FootballDefensiveStatsGraphQLDto> defensiveStats) {
        this.defensiveStats = defensiveStats;
    }
}
