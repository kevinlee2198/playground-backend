package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    private final ScheduledGameCreator scheduledGameCreator;
    private final LeagueRepository leagueRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterUsers rosterUsers;
    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameResultRepository gameResultRepository;
    private final LeaguePermissionContext permissionContext;
    private final LeagueGameReadGate leagueGameReadGate;
    private final ApplicationEventPublisher eventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameCommands gameCommands;
    private final OwnerArchiveGate ownerArchiveGate;
    private final GameLifecycleService gameLifecycleService;

    @Autowired
    LeagueScheduleServiceImpl(
            ScheduledGameCreator scheduledGameCreator,
            LeagueRepository leagueRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterUsers rosterUsers,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameResultRepository gameResultRepository,
            LeaguePermissionContext permissionContext,
            LeagueGameReadGate leagueGameReadGate,
            ApplicationEventPublisher eventPublisher,
            GameWriteGate gameWriteGate,
            GameCommands gameCommands,
            OwnerArchiveGate ownerArchiveGate,
            GameLifecycleService gameLifecycleService) {
        this.scheduledGameCreator = scheduledGameCreator;
        this.leagueRepository = leagueRepository;
        this.teamRepository = teamRepository;
        this.rosterUsers = rosterUsers;
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameResultRepository = gameResultRepository;
        this.permissionContext = permissionContext;
        this.leagueGameReadGate = leagueGameReadGate;
        this.eventPublisher = eventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameCommands = gameCommands;
        this.ownerArchiveGate = ownerArchiveGate;
        this.gameLifecycleService = gameLifecycleService;
    }

    @Override
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        return scheduledGameCreator.create(request, principal);
    }

    @Override
    public CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(requests) || requests.size() > MAX_SCHEDULED_GAMES_BATCH) {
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
    public Game forfeitGame(Long gameId, Long winnerSideId, PlaygroundPrincipal principal) {
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(GameNotFoundException::new);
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
        if (!GameResultStateRules.canForfeit(game.getGameStatus(), existing)) {
            throw new InvalidGameStatusTransitionException(game.getGameStatus());
        }

        GameSide winner = gameSideRepository
                .findById(winnerSideId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(winnerSideId));
        if (winner.getGame() == null || !winner.getGame().getId().equals(gameId)) {
            throw new InvalidScheduleInputException(
                    "TeamInstance " + winnerSideId + " does not belong to game " + gameId);
        }

        Game saved = gameLifecycleService.forfeit(gameId);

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
        result.setForfeitWinnerSideId(winnerSideId);
        gameResultRepository.save(result);

        eventPublisher.publishEvent(
                new GameForfeitedEvent(saved.getId(), league.getId(), winnerSideId, principal.id()));
        log.debug("Forfeited game {} with winner side {}", saved.getId(), winnerSideId);
        return saved;
    }

    @Override
    @Transactional
    public GameSide refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository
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
        LockedGame locked =
                gameWriteGate.lockForWrite(gameId).orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));
        Long leagueTeamId = gameSideRepository
                .findLeagueTeamIdById(teamInstanceId)
                .orElseThrow(() -> new TeamInstanceNotFoundException(teamInstanceId));

        Long leagueId = locked.game().getLeagueId();
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        if (locked.parentLock().readOnlyGameIds().contains(gameId)) {
            throw new LeagueArchivedException(leagueId);
        }

        LeagueTeam leagueTeam =
                teamRepository.findById(leagueTeamId).orElseThrow(() -> new LeagueTeamNotFoundException(leagueTeamId));
        Set<Long> userIds = rosterUsers.realUserIdsForTeam(leagueTeamId);
        GameSide side =
                gameCommands.refreshSide(locked, teamInstanceId, leagueTeam.getName(), leagueTeam.getColor(), userIds);
        log.debug("Refreshed side {} from league team {} ({} members)", teamInstanceId, leagueTeamId, userIds.size());
        return side;
    }
}
