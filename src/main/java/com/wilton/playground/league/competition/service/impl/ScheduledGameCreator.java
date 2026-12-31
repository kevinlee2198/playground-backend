package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.domain.Person;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
    private final LeagueTeamPlayerRepository playerRepository;
    private final GameService gameService;
    private final GameWriteGate gameWriteGate;
    private final GameSideService gameSideService;
    private final GameCommands gameCommands;
    private final LeaguePermissionContext permissionContext;
    private final OwnerArchiveGate ownerArchiveGate;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    ScheduledGameCreator(
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamPlayerRepository playerRepository,
            GameService gameService,
            GameWriteGate gameWriteGate,
            GameSideService gameSideService,
            GameCommands gameCommands,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate,
            ApplicationEventPublisher eventPublisher) {
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
        this.gameService = gameService;
        this.gameWriteGate = gameWriteGate;
        this.gameSideService = gameSideService;
        this.gameCommands = gameCommands;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Game create(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        if (request.homeTeamId().equals(request.awayTeamId())) {
            throw new InvalidScheduleInputException("Home and away teams must differ");
        }

        Long seasonId = request.seasonId();
        League league = seasonRepository
                .findLeagueIdById(seasonId)
                .flatMap(leagueRepository::findById)
                .orElseThrow(() -> new SeasonNotFoundException(seasonId));
        permissionContext.requireReadable(
                principal, permissionContext.leagueResource(league), () -> new SeasonNotFoundException(seasonId));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());
        seasonRepository.lockForNewGame(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));

        GameMetadataRequest defaults = league.getGameDefaults();
        if (defaults == null) {
            throw new IllegalStateException("League " + league.getId() + " has no gameDefaults to schedule with");
        }
        if (defaults.getParticipationType() != ParticipationType.TEAM) {
            throw new InvalidScheduleInputException("Scheduled league games need a team format");
        }

        LeagueTeam homeTeam = requireTeam(request.homeTeamId(), seasonId);
        LeagueTeam awayTeam = requireTeam(request.awayTeamId(), seasonId);

        CreateGameRequest gameRequest = new CreateGameRequest();
        gameRequest.setLocalStart(request.localStart());
        gameRequest.setTimeZone(league.getTimezone());
        gameRequest.setDescription(request.description());
        gameRequest.setPlace(request.place());
        gameRequest.setVisibility(request.visibility());
        gameRequest.setSeasonId(seasonId);
        gameRequest.setKind(request.kind());
        gameRequest.setMetadata(defaults);
        Game game = gameService.createGame(gameRequest, principal);

        LockedGame locked = gameWriteGate.lockForWrite(game.getId()).orElseThrow();
        Map<Long, List<Person>> players = playersOf(homeTeam, awayTeam);
        for (LeagueTeam team : List.of(homeTeam, awayTeam)) {
            GameSide side = gameSideService.addSide(
                    locked, new AddSideRequest(null, game.getId(), null, null, null, team.getId()), principal);
            gameCommands.put(locked, side, players.getOrDefault(team.getId(), List.of()));
        }

        eventPublisher.publishEvent(new GameScheduledEvent(game.getId(), league.getId(), seasonId, principal.id()));
        return game;
    }

    private LeagueTeam requireTeam(Long teamId, Long seasonId) {
        LeagueTeam team = teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        if (team.getArchivedAt() != null) {
            throw new ArchivedLeagueTeamException(teamId);
        }
        if (!team.getSeasonId().equals(seasonId)) {
            throw new InvalidScheduleInputException("Team " + teamId + " does not belong to season " + seasonId);
        }
        return team;
    }

    private Map<Long, List<Person>> playersOf(LeagueTeam homeTeam, LeagueTeam awayTeam) {
        return playerRepository
                .findByTeamIdInAndEndedAtIsNullOrderByJoinedAtAscIdAsc(Set.of(homeTeam.getId(), awayTeam.getId()))
                .stream()
                .collect(Collectors.groupingBy(
                        LeagueTeamPlayer::getTeamId,
                        Collectors.mapping(LeagueTeamPlayer::getPerson, Collectors.toList())));
    }
}
