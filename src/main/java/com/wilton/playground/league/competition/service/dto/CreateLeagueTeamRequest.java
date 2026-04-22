package com.wilton.playground.league.competition.service.dto;

/**
 * Captain is intentionally not settable at create time — a team's captain invariant requires a
 * non-removed roster entry for the captain user. Callers must create, roster, then set via
 * {@code setLeagueTeamCaptain}. {@code copyTeamsFromPreviousSeason} handles captain carry-over
 * internally inside the same transaction.
 */
public record CreateLeagueTeamRequest(Long seasonId, String name, String color) {}
