package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.Division;
import java.util.List;

public record SeasonTable(Division division, List<StandingRow> rows) {}
