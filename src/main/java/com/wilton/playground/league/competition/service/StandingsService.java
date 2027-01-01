package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.service.dto.SeasonTable;
import java.util.List;

public interface StandingsService {

    List<SeasonTable> tablesOfSeason(Long seasonId);
}
