package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.GameCancelledEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    static final String LEAGUE_RESOURCE_KIND = "league";

    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final LeaguePlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public LeagueScheduleServiceImpl(
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            LeaguePlayerRepository playerRepository,
            GameRepository gameRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher) {
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        if (request.getHomeTeamId().equals(request.getAwayTeamId())) {
            throw new IllegalArgumentException("Home and away teams must differ");
        }

        League league = leagueRepository
                .findById(request.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(request.getLeagueId()));
        if (league.getStatus() == LeagueStatus.ARCHIVED) {
            throw new LeagueArchivedException(league.getId());
        }
        permissionContext.assertAllowed(
                principal, leagueResource(league.getId(), attrsFor(league)), PlaygroundResourceAction.UPDATE);

        Season season = null;
        if (request.getSeasonId() != null) {
            season = seasonRepository
                    .findById(request.getSeasonId())
                    .orElseThrow(() -> new SeasonNotFoundException(request.getSeasonId()));
            if (!season.getLeagueId().equals(league.getId())) {
                throw new IllegalArgumentException(
                        "Season " + season.getId() + " does not belong to league " + league.getId());
            }
        }

        LeagueTeam homeTeam = requireTeam(request.getHomeTeamId(), season, league.getId());
        LeagueTeam awayTeam = requireTeam(request.getAwayTeamId(), season, league.getId());

        CreateGameRequest gameRequest = new CreateGameRequest();
        gameRequest.setStartDate(request.getStartDate());
        gameRequest.setSportType(league.getSportType());
        gameRequest.setDescription(request.getDescription());
        gameRequest.setLocation(request.getLocation());
        gameRequest.setVisibility(request.getVisibility());
        gameRequest.setLeagueId(league.getId());
        gameRequest.setSeasonId(season != null ? season.getId() : null);
        Game game = gameService.createGame(gameRequest, principal);

        createTeamInstanceFor(game.getId(), homeTeam, principal);
        createTeamInstanceFor(game.getId(), awayTeam, principal);

        eventPublisher.publishEvent(new GameScheduledEvent(
                game.getId(), league.getId(), season != null ? season.getId() : null, principal.id()));
        log.debug(
                "Scheduled game {} in league {} season {} between teams {}/{}",
                game.getId(),
                league.getId(),
                season != null ? season.getId() : null,
                homeTeam.getId(),
                awayTeam.getId());
        return game;
    }

    @Override
    @Transactional
    public Game rescheduleGame(Long gameId, Instant newStartDate, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        if (game.getGameStatus() != GameStatus.SCHEDULED) {
            throw new IllegalStateException(
                    "Only SCHEDULED games may be rescheduled (was " + game.getGameStatus() + ")");
        }
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        permissionContext.assertAllowed(
                principal, leagueResource(league.getId(), attrsFor(league)), PlaygroundResourceAction.UPDATE);

        Instant oldStartDate = game.getStartDate();
        game.setStartDate(newStartDate);
        Game saved = gameRepository.save(game);
        eventPublisher.publishEvent(
                new GameRescheduledEvent(saved.getId(), league.getId(), oldStartDate, newStartDate, principal.id()));
        log.debug("Rescheduled game {} from {} to {}", saved.getId(), oldStartDate, newStartDate);
        return saved;
    }

    @Override
    @Transactional
    public Game cancelGame(Long gameId, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        permissionContext.assertAllowed(
                principal, leagueResource(league.getId(), attrsFor(league)), PlaygroundResourceAction.UPDATE);

        // FSM enforces SCHEDULED → CANCELLED only; any other source state throws
        // InvalidGameStatusTransitionException.
        GameStatus next = game.getGameStatus().next(GameLifecycleEvent.CANCEL);
        game.setGameStatus(next);
        Game saved = gameRepository.save(game);
        eventPublisher.publishEvent(new GameCancelledEvent(saved.getId(), league.getId(), principal.id()));
        log.debug("Cancelled game {}", saved.getId());
        return saved;
    }

    private Game requireLeagueGame(Long gameId) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new IllegalArgumentException("Game " + gameId + " not found"));
        if (game.getLeagueId() == null) {
            throw new IllegalArgumentException("Game " + gameId + " is not a league-scoped game");
        }
        return game;
    }

    private LeagueTeam requireTeam(Long teamId, Season season, Long leagueId) {
        LeagueTeam team = teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
        if (team.getArchivedAt() != null) {
            throw new ArchivedLeagueTeamException(teamId);
        }
        if (season != null && !team.getSeasonId().equals(season.getId())) {
            throw new IllegalArgumentException("Team " + teamId + " does not belong to season " + season.getId());
        }
        // Even without a season filter, every team must belong to the same league as the request.
        // teams sit under seasons which sit under leagues — verify via the team's season.
        Season teamSeason = seasonRepository
                .findById(team.getSeasonId())
                .orElseThrow(() -> new SeasonNotFoundException(team.getSeasonId()));
        if (!teamSeason.getLeagueId().equals(leagueId)) {
            throw new IllegalArgumentException("Team " + teamId + " does not belong to league " + leagueId);
        }
        return team;
    }

    private void createTeamInstanceFor(Long gameId, LeagueTeam team, PlaygroundPrincipal principal) {
        Set<Long> userIds = realUserIdsForTeam(team.getId());
        CreateTeamInstanceRequest tiRequest = new CreateTeamInstanceRequest();
        tiRequest.setGameId(gameId);
        tiRequest.setName(team.getName());
        tiRequest.setUserIds(userIds);
        tiRequest.setSourceTeamId(team.getId());
        tiRequest.setColor(team.getColor());
        gameParticipantService.createTeamInstance(tiRequest, principal);
    }

    /**
     * Snapshots the team's currently-active roster down to real-user IDs (placeholders excluded:
     * a placeholder LeaguePlayer has {@code userId == null} so it cannot become a TeamInstance
     * roster member, which is keyed by PlaygroundUser).
     */
    private Set<Long> realUserIdsForTeam(Long teamId) {
        List<LeagueTeamRoster> rosterEntries = rosterRepository.findByTeamIdAndRemovedAtIsNull(teamId);
        if (rosterEntries.isEmpty()) {
            return Set.of();
        }
        List<Long> playerIds =
                rosterEntries.stream().map(LeagueTeamRoster::getPlayerId).toList();
        return playerRepository.findByIdIn(playerIds).stream()
                .map(LeaguePlayer::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private PermissionResource leagueResource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(LEAGUE_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> attrsFor(League league) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put(
                "visibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));
        return attrs;
    }
}
