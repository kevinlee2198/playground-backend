package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PickleballStatisticsRepository extends JpaRepository<PickleballStatistics, StatisticEntityId> {}
