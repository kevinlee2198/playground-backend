package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class LeagueSeasons {

    private final LeagueTeamRepository teamRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final Communities communities;

    @Autowired
    LeagueSeasons(
            LeagueTeamRepository teamRepository,
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            Communities communities) {
        this.teamRepository = teamRepository;
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.communities = communities;
    }

    SeasonInLeague lockSeason(Long seasonId) {
        League league = lockedLeague(
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId)));
        return seasonIn(league, seasonId);
    }

    TeamInLeague lockTeam(Long teamId) {
        League league = lockedLeague(
                teamRepository.findLeagueIdById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId)));
        LeagueTeam team = teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        return new TeamInLeague(team, seasonIn(league, team.getSeasonId()));
    }

    Map<Long, SeasonInLeague> findSeasons(Collection<Long> seasonIds) {
        List<Season> seasons = seasonRepository.findAllById(seasonIds);
        Map<Long, League> leagues =
                leagueRepository
                        .findAllById(seasons.stream().map(Season::getLeagueId).collect(Collectors.toSet()))
                        .stream()
                        .collect(Collectors.toMap(League::getId, Function.identity()));
        return seasons.stream()
                .collect(Collectors.toMap(
                        Season::getId, season -> new SeasonInLeague(season, leagues.get(season.getLeagueId()))));
    }

    Map<Long, TeamInLeague> findTeams(Collection<Long> teamIds) {
        List<LeagueTeam> teams = teamRepository.findAllById(teamIds);
        Map<Long, SeasonInLeague> seasons =
                findSeasons(teams.stream().map(LeagueTeam::getSeasonId).collect(Collectors.toSet()));
        return teams.stream()
                .collect(Collectors.toMap(
                        LeagueTeam::getId, team -> new TeamInLeague(team, seasons.get(team.getSeasonId()))));
    }

    private League lockedLeague(Long leagueId) {
        return (League) communities.lock(CommunityKind.LEAGUE, leagueId);
    }

    private SeasonInLeague seasonIn(League league, Long seasonId) {
        return new SeasonInLeague(
                seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId)), league);
    }

    record SeasonInLeague(Season season, League league) {

        boolean isOpen() {
            return !league.isArchived() && season.getStatus() == SeasonStatus.ACTIVE;
        }

        void requireOpen() {
            if (!isOpen()) {
                throw new WrongStateException();
            }
        }
    }

    record TeamInLeague(LeagueTeam team, SeasonInLeague season) {

        Long leagueId() {
            return season.league().getId();
        }

        boolean isOpen() {
            return season.isOpen() && team.getArchivedAt() == null;
        }

        void requireOpen() {
            if (!isOpen()) {
                throw new WrongStateException();
            }
        }

        PermissionResource resource() {
            return LeaguePermissionContext.teamResource(team.getId(), season.league());
        }

        PermissionResource resourceOf(LeagueTeamPlayer player) {
            return LeaguePermissionContext.teamPlayerResource(player, leagueId());
        }
    }
}
