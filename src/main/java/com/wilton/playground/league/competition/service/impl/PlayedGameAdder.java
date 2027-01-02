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
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class PlayedGameAdder {

    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository teamRepository;
    private final OwnerArchiveGate ownerArchiveGate;
    private final LeaguePermissionContext permissionContext;
    private final GameRecordingService gameRecordingService;

    @Autowired
    PlayedGameAdder(
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository teamRepository,
            OwnerArchiveGate ownerArchiveGate,
            LeaguePermissionContext permissionContext,
            GameRecordingService gameRecordingService) {
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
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
        if (!permissionContext.isAllowed(principal, leagueResource, PlaygroundResourceAction.UPDATE)) {
            requireCaptain(request, league, principal);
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
        Long leagueId =
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        ownerArchiveGate.lockArchived(leagueId);
        Season season = seasonRepository
                .findWithShareLockById(seasonId)
                .orElseThrow(() -> new SeasonNotFoundException(seasonId));
        return new SeasonInLeague(season, leagueRepository.findById(leagueId).orElseThrow());
    }

    private void requireCaptain(LogLeagueGameRequest request, League league, PlaygroundPrincipal principal) {
        PermissionResource home = LeaguePermissionContext.teamResource(request.homeTeamId(), league);
        PermissionResource away = LeaguePermissionContext.teamResource(request.awayTeamId(), league);
        if (!permissionContext.isAllowed(principal, home, PlaygroundResourceAction.ADD_PLAYED_GAME)) {
            permissionContext.assertAllowed(principal, away, PlaygroundResourceAction.ADD_PLAYED_GAME);
        }
    }

    private void requireTeamsOf(Long seasonId, Set<Long> teamIds) {
        long inTheSeason = teamRepository.findAllById(teamIds).stream()
                .filter(team ->
                        team.getArchivedAt() == null && team.getSeasonId().equals(seasonId))
                .count();
        if (inTheSeason < teamIds.size()) {
            throw new WrongStateException();
        }
    }
}
