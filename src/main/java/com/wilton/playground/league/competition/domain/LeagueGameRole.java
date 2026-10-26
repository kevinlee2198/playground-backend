package com.wilton.playground.league.competition.domain;

/**
 * The viewer's league-derived relationship to a game ({@code Game.viewerLeagueRole}). Display only; never
 * gate on it. Precedence: {@code ADMIN > CAPTAIN > PARTICIPANT}. There is no spectator value — a viewer
 * who cannot read the league, or holds no role in it, gets {@code null}.
 */
public enum LeagueGameRole {
    ADMIN,
    CAPTAIN,
    PARTICIPANT
}
