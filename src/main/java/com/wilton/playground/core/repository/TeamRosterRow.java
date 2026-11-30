package com.wilton.playground.core.repository;

/**
 * One roster member of a team instance, with the team's game, from {@link TeamInstanceRepository#findRosterRowsByIdIn}.
 * A team with no members gives one row whose user id is null.
 */
public interface TeamRosterRow {

    Long getTeamInstanceId();

    Long getGameId();

    Long getUserId();
}
