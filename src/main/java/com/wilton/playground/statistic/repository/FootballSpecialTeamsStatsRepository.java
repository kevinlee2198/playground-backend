package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FootballSpecialTeamsStatsRepository
        extends JpaRepository<FootballSpecialTeamsStats, Long>, JpaSpecificationExecutor<FootballSpecialTeamsStats> {}
