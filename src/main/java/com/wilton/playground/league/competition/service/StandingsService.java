package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.List;

public interface StandingsService {

    List<StandingRow> standingsForSeason(Long seasonId);
}
