package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.ComingGamesInSeasonRow;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
import com.wilton.playground.league.competition.repository.TeamsInSeasonRow;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class SeasonSchedules {

    private static final int MIN_TEAMS = 2;

    private final SeasonGameRepository seasonGameRepository;
    private final LeagueTeamRepository teamRepository;

    @Autowired
    SeasonSchedules(SeasonGameRepository seasonGameRepository, LeagueTeamRepository teamRepository) {
        this.seasonGameRepository = seasonGameRepository;
        this.teamRepository = teamRepository;
    }

    Map<Long, SeasonSchedule> findBySeasonIds(Set<Long> seasonIds) {
        if (seasonIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<ComingGamesInSeasonRow>> games =
                seasonGameRepository.findWhereGamesAreComing(seasonIds, Instant.now()).stream()
                        .collect(Collectors.groupingBy(ComingGamesInSeasonRow::getSeasonId));
        Map<Long, List<TeamsInSeasonRow>> teams = teamRepository.countActiveTeams(seasonIds).stream()
                .collect(Collectors.groupingBy(TeamsInSeasonRow::getSeasonId));
        return seasonIds.stream()
                .collect(Collectors.toMap(
                        id -> id,
                        id -> new SeasonSchedule(
                                games.getOrDefault(id, List.of()), teams.getOrDefault(id, List.of()))));
    }

    record SeasonSchedule(Collection<ComingGamesInSeasonRow> comingGames, Collection<TeamsInSeasonRow> teams) {

        boolean canBePublished(League league, Long divisionId) {
            boolean isFree = divisionId == null ? comingGames.isEmpty() && !isSplit() : !hasItsOwnGames(divisionId);
            return isFree
                    && teamsIn(divisionId) >= MIN_TEAMS
                    && league.getGameDefaults() != null
                    && league.getGameDefaults().getParticipationType() == ParticipationType.TEAM;
        }

        boolean canBeTakenBack(Long divisionId) {
            return divisionId == null
                    ? !comingGames.isEmpty() && comingGames.stream().allMatch(games -> games.getDivisionId() == null)
                    : hasItsOwnGames(divisionId);
        }

        private boolean hasItsOwnGames(Long divisionId) {
            return comingGames.stream().anyMatch(games -> divisionId.equals(games.getDivisionId()));
        }

        private boolean isSplit() {
            return teams.stream().anyMatch(row -> row.getDivisionId() != null);
        }

        private long teamsIn(Long divisionId) {
            return teams.stream()
                    .filter(row -> Objects.equals(divisionId, row.getDivisionId()))
                    .mapToLong(TeamsInSeasonRow::getTeams)
                    .sum();
        }
    }
}
