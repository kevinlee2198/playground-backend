package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.League;

public record ArchivedLeague(League league, int cancelledGameCount) {}
