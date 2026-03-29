package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FootballDefensiveStatsRepository
        extends JpaRepository<FootballDefensiveStats, Long>, JpaSpecificationExecutor<FootballDefensiveStats> {}
