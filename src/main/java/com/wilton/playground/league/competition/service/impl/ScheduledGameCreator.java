package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class ScheduledGameCreator {

    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterUsers rosterUsers;
    private final GameService gameService;
    private final GameWriteGate gameWriteGate;
    private final GameParticipantService gameParticipantService;
    private final LeaguePermissionContext permissionContext;
    private final OwnerArchiveGate ownerArchiveGate;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    ScheduledGameCreator(
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterUsers rosterUsers,
            GameService gameService,
            GameWriteGate gameWriteGate,
            GameParticipantService gameParticipantService,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate,
            ApplicationEventPublisher eventPublisher) {
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
        this.rosterUsers = rosterUsers;
        this.gameService = gameService;
        this.gameWriteGate = gameWriteGate;
        this.gameParticipantService = gameParticipantService;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Game create(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        if (request.homeTeamId().equals(request.awayTeamId())) {
            throw new InvalidScheduleInputException("Home and away teams must differ");
        }

        League league = leagueRepository
                .findById(request.leagueId())
                .orElseThrow(() -> new LeagueNotFoundException(request.leagueId()));
        permissionContext.requireReadable(
                principal,
                permissionContext.leagueResource(league),
                () -> new LeagueNotFoundException(request.leagueId()));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        Season season = null;
        if (request.seasonId() != null) {
            season = seasonRepository
                    .findById(request.seasonId())
                    .orElseThrow(() -> new SeasonNotFoundException(request.seasonId()));
            if (!season.getLeagueId().equals(league.getId())) {
                throw new InvalidScheduleInputException(
                        "Season " + season.getId() + " does not belong to league " + league.getId());
            }
        }

        GameMetadataRequest defaults = league.getGameDefaults();
        if (defaults == null) {
            throw new IllegalStateException("League " + league.getId() + " has no gameDefaults to schedule with");
        }
        if (defaults.getParticipationType() != ParticipationType.TEAM) {
            throw new InvalidScheduleInputException("Scheduled league games need a team format");
        }

        Map<Long, Season> seasonCache = new HashMap<>();
        LeagueTeam homeTeam = requireTeam(request.homeTeamId(), season, league.getId(), seasonCache);
        LeagueTeam awayTeam = requireTeam(request.awayTeamId(), season, league.getId(), seasonCache);

        Long seasonId = season == null ? null : season.getId();
        CreateGameRequest gameRequest = new CreateGameRequest();
        gameRequest.setLocalStart(request.localStart());
        gameRequest.setTimeZone(league.getTimezone());
        gameRequest.setDescription(request.description());
        gameRequest.setPlace(request.place());
        gameRequest.setVisibility(request.visibility());
        gameRequest.setLeagueId(league.getId());
        gameRequest.setSeasonId(seasonId);
        gameRequest.setMetadata(defaults);
        Game game = gameService.createGame(gameRequest, principal);

        LockedGame locked = gameWriteGate.lockForWrite(game.getId()).orElseThrow();
        Set<Long> homePlayers = rosterUsers.realUserIdsForTeam(homeTeam.getId());
        Set<Long> awayPlayers = new HashSet<>(rosterUsers.realUserIdsForTeam(awayTeam.getId()));
        awayPlayers.removeAll(homePlayers);
        createTeamInstanceFor(locked, homeTeam, homePlayers, principal);
        createTeamInstanceFor(locked, awayTeam, awayPlayers, principal);

        eventPublisher.publishEvent(new GameScheduledEvent(game.getId(), league.getId(), seasonId, principal.id()));
        return game;
    }

    private LeagueTeam requireTeam(Long teamId, Season requestSeason, Long leagueId, Map<Long, Season> seasonCache) {
        LeagueTeam team = teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        if (team.getArchivedAt() != null) {
            throw new ArchivedLeagueTeamException(teamId);
        }
        if (requestSeason != null && !team.getSeasonId().equals(requestSeason.getId())) {
            throw new InvalidScheduleInputException(
                    "Team " + teamId + " does not belong to season " + requestSeason.getId());
        }
        Season teamSeason = requestSeason != null
                ? requestSeason
                : seasonCache.computeIfAbsent(
                        team.getSeasonId(),
                        id -> seasonRepository.findById(id).orElseThrow(() -> new SeasonNotFoundException(id)));
        if (!teamSeason.getLeagueId().equals(leagueId)) {
            throw new InvalidScheduleInputException("Team " + teamId + " does not belong to league " + leagueId);
        }
        return team;
    }

    private void createTeamInstanceFor(
            LockedGame locked, LeagueTeam team, Set<Long> userIds, PlaygroundPrincipal principal) {
        CreateTeamInstanceRequest tiRequest = new CreateTeamInstanceRequest();
        tiRequest.setName(team.getName());
        tiRequest.setUserIds(userIds);
        tiRequest.setLeagueTeamId(team.getId());
        tiRequest.setColor(team.getColor());
        gameParticipantService.createTeamInstance(locked, tiRequest, principal);
    }
}
