package com.wilton.playground.statistic.domain.basketball;

/**
 * Internal representation of the points a team has scored in a game
 * @param gameId the game
 * @param teamInstanceId the team scoring the points
 * @param points how many points were scored by the team
 */
public record InternalBasketballGameTeamScore(
        Long gameId,
        Long teamInstanceId,
        Long points
) {
}
