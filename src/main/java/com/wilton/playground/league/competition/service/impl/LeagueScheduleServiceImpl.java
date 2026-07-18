package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.GameCancelledEvent;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.TeamInstanceRefreshedFromTemplateEvent;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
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
import org.springframework.context.annotation.Lazy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    static final String LEAGUE_RESOURCE_KIND = ResourceKinds.LEAGUE;

    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final LeaguePlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameResultRepository gameResultRepository;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;

    // Self-reference resolved lazily so the per-row tx via REQUIRES_NEW on
    // createScheduledGame is interception-aware when called from createScheduledGames.
    private final LeagueScheduleService self;

    @Autowired
    public LeagueScheduleServiceImpl(
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            LeaguePlayerRepository playerRepository,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameResultRepository gameResultRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            @Lazy LeagueScheduleService self) {
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameResultRepository = gameResultRepository;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
        this.self = self;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        if (request.homeTeamId().equals(request.awayTeamId())) {
            throw new InvalidScheduleInputException("Home and away teams must differ");
        }

        League league = leagueRepository
                .findById(request.leagueId())
                .orElseThrow(() -> new LeagueNotFoundException(request.leagueId()));
        if (league.getStatus() == LeagueStatus.ARCHIVED) {
            throw new LeagueArchivedException(league.getId());
        }
        assertLeagueAllowed(principal, league, PlaygroundResourceAction.UPDATE);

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

        LeagueGameDefaults defaults = league.getGameDefaults();
        if (defaults == null) {
            // Invariant: createLeague requires gameDefaults for every league sport, so this is
            // non-null for any league created through the API. Guard defensively so a malformed
            // league row fails fast instead of NPEing in GameMetadataServiceImpl.createGameMetadata.
            throw new IllegalStateException("League " + league.getId() + " has no gameDefaults to schedule with");
        }

        Map<Long, Season> seasonCache = new HashMap<>();
        LeagueTeam homeTeam = requireTeam(request.homeTeamId(), season, league.getId(), seasonCache);
        LeagueTeam awayTeam = requireTeam(request.awayTeamId(), season, league.getId(), seasonCache);

        Long seasonId = season == null ? null : season.getId();
        CreateGameRequest gameRequest = new CreateGameRequest();
        gameRequest.setStartDate(request.startDate());
        gameRequest.setSportType(league.getSportType());
        gameRequest.setDescription(request.description());
        gameRequest.setLocation(request.location());
        gameRequest.setVisibility(request.visibility());
        gameRequest.setLeagueId(league.getId());
        gameRequest.setSeasonId(seasonId);
        gameRequest.setMetadata(toGameMetadataRequest(defaults));
        Game game = gameService.createGame(gameRequest, principal);

        createTeamInstanceFor(game.getId(), homeTeam, principal);
        createTeamInstanceFor(game.getId(), awayTeam, principal);

        eventPublisher.publishEvent(new GameScheduledEvent(game.getId(), league.getId(), seasonId, principal.id()));
        log.debug(
                "Scheduled game {} in league {} season {} between teams {}/{}",
                game.getId(),
                league.getId(),
                seasonId,
                homeTeam.getId(),
                awayTeam.getId());
        return game;
    }

    @Override
    public CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal) {
        if (requests == null || requests.isEmpty() || requests.size() > MAX_SCHEDULED_GAMES_BATCH) {
            int submitted = requests == null ? 0 : requests.size();
            throw new BatchCapExceededException(submitted, MAX_SCHEDULED_GAMES_BATCH);
        }
        List<CreateScheduledGamesServiceResult.Item> items = new ArrayList<>(requests.size());
        for (int i = 0; i < requests.size(); i++) {
            CreateScheduledGameRequest row = requests.get(i);
            try {
                Game game = self.createScheduledGame(row, principal);
                items.add(new CreateScheduledGamesServiceResult.Item.Success(i, game));
            } catch (Exception e) {
                items.add(new CreateScheduledGamesServiceResult.Item.Failure(i, e));
            }
        }
        return new CreateScheduledGamesServiceResult(items);
    }

    @Override
    @Transactional
    public Game rescheduleGame(Long gameId, Instant newStartDate, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        if (game.getGameStatus() != GameStatus.SCHEDULED) {
            throw new InvalidScheduleInputException(
                    "Only SCHEDULED games may be rescheduled (was " + game.getGameStatus() + ")");
        }
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        assertLeagueAllowed(principal, league, PlaygroundResourceAction.UPDATE);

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
        assertLeagueAllowed(principal, league, PlaygroundResourceAction.UPDATE);

        // FSM enforces SCHEDULED → CANCELLED only; any other source state throws
        // InvalidGameStatusTransitionException.
        GameStatus next = game.getGameStatus().next(GameLifecycleEvent.CANCEL);
        game.setGameStatus(next);
        Game saved = gameRepository.save(game);
        eventPublisher.publishEvent(new GameCancelledEvent(saved.getId(), league.getId(), principal.id()));
        log.debug("Cancelled game {}", saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public Game forfeitGame(Long gameId, Long winnerTeamInstanceId, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        assertLeagueAllowed(principal, league, PlaygroundResourceAction.UPDATE);

        TeamInstance winner = teamInstanceRepository
                .findById(winnerTeamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(winnerTeamInstanceId));
        if (winner.getGame() == null || !winner.getGame().getId().equals(gameId)) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + winnerTeamInstanceId + " does not belong to game " + gameId);
        }

        // FSM enforces legal source states (SCHEDULED, IN_PROGRESS, COMPLETE → FORFEITED).
        // FORFEITED, CANCELLED, FINALIZED reject.
        GameStatus next = game.getGameStatus().next(GameLifecycleEvent.FORFEIT);
        game.setGameStatus(next);
        Game saved = gameRepository.save(game);

        // Upsert: pessimistic-lock the row if it already exists (e.g. someone reported but didn't
        // confirm) so the admin forfeit overwrites cleanly without a PK violation.
        Instant now = Instant.now();
        GameResult result = gameResultRepository.findWithLockById(saved.getId()).orElseGet(() -> {
            GameResult fresh = new GameResult();
            fresh.setId(saved.getId());
            return fresh;
        });
        result.setReportedById(principal.id());
        result.setReportedAt(now);
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        result.setForfeitWinnerTeamInstanceId(winnerTeamInstanceId);
        gameResultRepository.save(result);

        eventPublisher.publishEvent(
                new GameForfeitedEvent(saved.getId(), league.getId(), winnerTeamInstanceId, principal.id()));
        log.debug("Forfeited game {} with winner team_instance {}", saved.getId(), winnerTeamInstanceId);
        return saved;
    }

    @Override
    @Transactional
    public TeamInstance refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal) {
        TeamInstance teamInstance = teamInstanceRepository
                .findById(teamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));
        if (teamInstance.getSourceTeamId() == null) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + teamInstanceId + " has no sourceTeamId — not refreshable from a LeagueTeam");
        }
        if (teamInstance.getGame() == null || teamInstance.getGame().getLeagueId() == null) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + teamInstanceId + " does not belong to a league-scoped game");
        }

        Long leagueId = teamInstance.getGame().getLeagueId();
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        assertLeagueAllowed(principal, league, PlaygroundResourceAction.UPDATE);

        LeagueTeam sourceTeam = teamRepository
                .findById(teamInstance.getSourceTeamId())
                .orElseThrow(() -> new LeagueTeamNotFoundException(teamInstance.getSourceTeamId()));

        teamInstance.setName(sourceTeam.getName());
        teamInstance.setColor(sourceTeam.getColor());
        Set<Long> currentRosterUserIds = realUserIdsForTeam(sourceTeam.getId());
        Set<PlaygroundUser> newRoster = currentRosterUserIds.stream()
                .map(playgroundUserRepository::getReferenceById)
                .collect(Collectors.toSet());
        teamInstance.setRoster(newRoster);
        TeamInstance saved = teamInstanceRepository.save(teamInstance);

        eventPublisher.publishEvent(new TeamInstanceRefreshedFromTemplateEvent(
                saved.getId(), sourceTeam.getId(), saved.getGame().getId(), principal.id()));
        log.debug(
                "Refreshed team_instance {} from league_team {} ({} roster members)",
                saved.getId(),
                sourceTeam.getId(),
                newRoster.size());
        return saved;
    }

    /**
     * Snapshots the league's stored {@link LeagueGameDefaults} into the core
     * {@link GameMetadataRequest} variant that {@code GameService.createGame} writes onto the new
     * game's per-sport metadata row. Exhaustive over the six sealed variants — the compiler enforces
     * completeness, so no {@code default} branch.
     */
    private static GameMetadataRequest toGameMetadataRequest(LeagueGameDefaults defaults) {
        return switch (defaults) {
            case LeagueGameDefaults.Basketball b -> new BasketballGameMetadataRequest(b.format(), b.periods());
            case LeagueGameDefaults.Football f -> new FootballGameMetadataRequest(f.format(), f.periods());
            case LeagueGameDefaults.Baseball b -> new BaseballGameMetadataRequest(b.innings());
            case LeagueGameDefaults.Tennis t ->
                new TennisGameMetadataRequest(t.format(), t.bestOf(), t.tiebreakFinalSet());
            case LeagueGameDefaults.Volleyball v ->
                new VolleyballGameMetadataRequest(
                        v.format(), v.bestOf(), v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
            case LeagueGameDefaults.Pickleball p ->
                new PickleballGameMetadataRequest(
                        p.format(), p.bestOf(), p.pointsPerGame(), p.winByTwo(), p.scoringType());
        };
    }

    private Game requireLeagueGame(Long gameId) {
        Game game = gameRepository.findById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        if (game.getLeagueId() == null) {
            throw new InvalidScheduleInputException("Game " + gameId + " is not a league-scoped game");
        }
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
        // Every team must belong to the request's league; teams sit under seasons which sit under
        // leagues, so we verify via the team's season. When the request pinned a season it was
        // already loaded and league-checked in createScheduledGame, and the team was just confirmed
        // to be in it — reuse it with no extra query. Otherwise load the team's season once, caching
        // it so home/away teams sharing a season don't re-fetch the same row.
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
        List<Long> playerIds = rosterRepository.findByTeamIdAndRemovedAtIsNull(teamId).stream()
                .map(LeagueTeamRoster::getPlayerId)
                .toList();
        return playerRepository.findByIdIn(playerIds).stream()
                .map(LeaguePlayer::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /**
     * Runs the Cerbos check and translates a denial into a typed {@link
     * InsufficientLeagueRoleException} (carrying the leagueId) so the controller maps it to the
     * {@code InsufficientLeagueRoleError} union member, instead of a raw {@code AccessDeniedException}
     * escaping as a top-level FORBIDDEN error outside the result union.
     */
    private void assertLeagueAllowed(PlaygroundPrincipal principal, League league, PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, leagueResource(league.getId(), attrsFor(league)), action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(league.getId(), "LEAGUE_ADMIN");
        }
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
                "leagueVisibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));
        return attrs;
    }
}
