package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.TeamInstanceRefreshedFromTemplateEvent;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.GameResultStateRules;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    private final ScheduledGameCreator scheduledGameCreator;
    private final LeagueRepository leagueRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterUsers rosterUsers;
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameResultRepository gameResultRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final LeaguePermissionContext permissionContext;
    private final LeagueGameReadGate leagueGameReadGate;
    private final ApplicationEventPublisher eventPublisher;
    private final GameEventPublisher gameEventPublisher;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    LeagueScheduleServiceImpl(
            ScheduledGameCreator scheduledGameCreator,
            LeagueRepository leagueRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterUsers rosterUsers,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameResultRepository gameResultRepository,
            PlaygroundUserRepository playgroundUserRepository,
            LeaguePermissionContext permissionContext,
            LeagueGameReadGate leagueGameReadGate,
            ApplicationEventPublisher eventPublisher,
            GameEventPublisher gameEventPublisher,
            OwnerArchiveGate ownerArchiveGate) {
        this.scheduledGameCreator = scheduledGameCreator;
        this.leagueRepository = leagueRepository;
        this.teamRepository = teamRepository;
        this.rosterUsers = rosterUsers;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameResultRepository = gameResultRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionContext = permissionContext;
        this.leagueGameReadGate = leagueGameReadGate;
        this.eventPublisher = eventPublisher;
        this.gameEventPublisher = gameEventPublisher;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        return scheduledGameCreator.create(request, principal);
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
                Game game = scheduledGameCreator.create(row, principal);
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
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        if (!GameResultStateRules.canReschedule(game.getGameStatus())) {
            throw new InvalidScheduleInputException(
                    "Only SCHEDULED games may be rescheduled (was " + game.getGameStatus() + ")");
        }

        Instant oldStartDate = game.getStartDate();
        game.setStartDate(newStartDate);
        Game saved = gameRepository.save(game);
        if (!newStartDate.equals(oldStartDate)) {
            gameEventPublisher.pushGameUpdated(gameId);
        }
        eventPublisher.publishEvent(
                new GameRescheduledEvent(saved.getId(), league.getId(), oldStartDate, newStartDate, principal.id()));
        log.debug("Rescheduled game {} from {} to {}", saved.getId(), oldStartDate, newStartDate);
        return saved;
    }

    @Override
    @Transactional
    public Game forfeitGame(Long gameId, Long winnerTeamInstanceId, PlaygroundPrincipal principal) {
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = leagueRepository
                .findById(game.getLeagueId())
                .orElseThrow(() -> new LeagueNotFoundException(game.getLeagueId()));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        GameResult existing = gameResultRepository.findWithLockById(gameId).orElse(null);
        GameStatus next = game.getGameStatus().next(GameLifecycleEvent.FORFEIT);
        if (!GameResultStateRules.canForfeit(game.getGameStatus(), existing)) {
            throw new InvalidGameStatusTransitionException(game.getGameStatus());
        }

        TeamInstance winner = teamInstanceRepository
                .findById(winnerTeamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(winnerTeamInstanceId));
        if (winner.getGame() == null || !winner.getGame().getId().equals(gameId)) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + winnerTeamInstanceId + " does not belong to game " + gameId);
        }

        game.setGameStatus(next);
        Game saved = gameRepository.save(game);

        Instant now = Instant.now();
        GameResult result = existing;
        if (result == null) {
            result = new GameResult();
            result.setId(saved.getId());
        }
        result.setReportedById(principal.id());
        result.setReportedAt(now);
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        result.setForfeitWinnerTeamInstanceId(winnerTeamInstanceId);
        gameResultRepository.save(result);

        eventPublisher.publishEvent(
                new GameForfeitedEvent(saved.getId(), league.getId(), winnerTeamInstanceId, principal.id()));
        gameEventPublisher.publishResultChanged(saved.getId());
        log.debug("Forfeited game {} with winner team_instance {}", saved.getId(), winnerTeamInstanceId);
        return saved;
    }

    @Override
    @Transactional
    public TeamInstance refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal) {
        Long gameId = teamInstanceRepository
                .findGameIdById(teamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));
        gameRepository
                .findLeagueIdById(gameId)
                .flatMap(leagueRepository::findAuthRowById)
                .ifPresent(league -> permissionContext.assertOwnerAdmin(
                        principal,
                        permissionContext.leagueResource(
                                league.getId(), league.getOrganizationId(), league.getVisibility()),
                        OwnerType.LEAGUE,
                        league.getId(),
                        PlaygroundResourceAction.UPDATE));
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));
        leagueLock.requireLockedFor(game);
        TeamInstance teamInstance = teamInstanceRepository
                .findWithLockById(teamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));
        if (teamInstance.getSourceTeamId() == null) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + teamInstanceId + " has no sourceTeamId — not refreshable from a LeagueTeam");
        }
        Long leagueId = game.getLeagueId();
        if (leagueId == null) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + teamInstanceId + " does not belong to a league-scoped game");
        }

        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(leagueId);
        }

        LeagueTeam sourceTeam = teamRepository
                .findById(teamInstance.getSourceTeamId())
                .orElseThrow(() -> new LeagueTeamNotFoundException(teamInstance.getSourceTeamId()));

        Set<Long> sourceRosterUserIds = rosterUsers.realUserIdsForTeam(sourceTeam.getId());
        Set<Long> rosterUserIds =
                teamInstance.getRoster().stream().map(PlaygroundUser::getId).collect(Collectors.toSet());
        boolean rosterDiffers = !sourceRosterUserIds.equals(rosterUserIds);
        boolean differs = rosterDiffers
                || !Objects.equals(teamInstance.getName(), sourceTeam.getName())
                || !Objects.equals(teamInstance.getColor(), sourceTeam.getColor());

        teamInstance.setName(sourceTeam.getName());
        teamInstance.setColor(sourceTeam.getColor());
        if (rosterDiffers) {
            teamInstance.setRoster(sourceRosterUserIds.stream()
                    .map(playgroundUserRepository::getReferenceById)
                    .collect(Collectors.toSet()));
        }
        TeamInstance saved = teamInstanceRepository.save(teamInstance);

        if (differs) {
            gameEventPublisher.pushGameUpdated(gameId);
        }
        eventPublisher.publishEvent(
                new TeamInstanceRefreshedFromTemplateEvent(saved.getId(), sourceTeam.getId(), gameId, principal.id()));
        log.debug(
                "Refreshed team_instance {} from league_team {} ({} roster members)",
                saved.getId(),
                sourceTeam.getId(),
                sourceRosterUserIds.size());
        return saved;
    }
}
