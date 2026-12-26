package com.wilton.playground.statistic.service;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

public interface GameStatsService {

    void deleteRows(Long gameId, SportType sportType, Set<Long> userIds);
}
