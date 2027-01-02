package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.service.GameRecordingService;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class PlayedGameAdder {

    private final SeasonRepository seasonRepository;
    private final LeagueSeasons leagueSeasons;
    private final OwnerArchiveGate ownerArchiveGate;
    private final LeaguePermissionContext permissionContext;
    private final GameRecordingService gameRecordingService;

    @Autowired
    PlayedGameAdder(
            SeasonRepository seasonRepository,
            LeagueSeasons leagueSeasons,
            OwnerArchiveGate ownerArchiveGate,
            LeaguePermissionContext permissionContext,
            GameRecordingService gameRecordingService) {
        this.seasonRepository = seasonRepository;
        this.leagueSeasons = leagueSeasons;
        this.ownerArchiveGate = ownerArchiveGate;
        this.permissionContext = permissionContext;
        this.gameRecordingService = gameRecordingService;
    }

    @Transactional
    public Game add(LogLeagueGameRequest request, PlaygroundPrincipal principal) {
        Optional<Game> addedBefore =
                gameRecordingService.findLoggedGame(principal.id(), request.requestId(), principal);
        if (addedBefore.isPresent()) {
            return addedBefore.get();
        }
        if (request.homeTeamId().equals(request.awayTeamId())) {
            throw new InputNotAcceptedException();
        }

        SeasonInLeague season = lockSeason(request.seasonId());
        League league = season.league();
        PermissionResource leagueResource = permissionContext.leagueResource(league);
        permissionContext.requireReadable(
                principal, leagueResource, () -> new SeasonNotFoundException(request.seasonId()));
        boolean isAdmin = permissionContext.isAllowed(principal, leagueResource, PlaygroundResourceAction.UPDATE);
        if (!isAdmin) {
            requireCaptain(request, league, principal);
        }
        if (league.isArchived()) {
            throw new LeagueArchivedException(league.getId());
        }
        if (!isAdmin) {
            season.requireOpen();
            gameRecordingService.requireUnderTheHourlyLimit(principal.id());
        }
        requireTeamsOf(request.seasonId(), Set.of(request.homeTeamId(), request.awayTeamId()));
        if (league.getGameDefaults().getParticipationType() != ParticipationType.TEAM) {
            throw new WrongStateException();
        }
        return gameRecordingService.logLeagueGame(request, league.getGameDefaults(), league.getTimezone(), principal);
    }

    private SeasonInLeague lockSeason(Long seasonId) {
        ownerArchiveGate.lockArchived(
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId)));
        seasonRepository.findWithShareLockById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        return leagueSeasons.findSeasons(Set.of(seasonId)).get(seasonId);
    }

    private void requireCaptain(LogLeagueGameRequest request, League league, PlaygroundPrincipal principal) {
        PermissionResource home = LeaguePermissionContext.teamResource(request.homeTeamId(), league);
        PermissionResource away = LeaguePermissionContext.teamResource(request.awayTeamId(), league);
        if (!permissionContext.isAllowed(principal, home, PlaygroundResourceAction.ADD_PLAYED_GAME)) {
            permissionContext.assertAllowed(principal, away, PlaygroundResourceAction.ADD_PLAYED_GAME);
        }
    }

    private void requireTeamsOf(Long seasonId, Set<Long> teamIds) {
        Collection<TeamInLeague> teams = leagueSeasons.findTeams(teamIds).values();
        boolean allPlayInTheSeason = teams.size() == teamIds.size()
                && teams.stream()
                        .allMatch(team -> team.team().getSeasonId().equals(seasonId)
                                && team.team().getArchivedAt() == null);
        if (!allPlayInTheSeason) {
            throw new WrongStateException();
        }
    }
}
