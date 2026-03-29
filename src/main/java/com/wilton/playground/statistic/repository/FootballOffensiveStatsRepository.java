package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FootballOffensiveStatsRepository
        extends JpaRepository<FootballOffensiveStats, Long>, JpaSpecificationExecutor<FootballOffensiveStats> {}
