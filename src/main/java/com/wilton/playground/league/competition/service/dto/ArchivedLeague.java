package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.League;

/** An archived league together with how many upcoming games that archive call cancelled. */
public record ArchivedLeague(League league, int cancelledGameCount) {}
