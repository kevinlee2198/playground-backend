package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.GameResultStateRules;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.LeagueGameCapabilities;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.ScoreValidationException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.exception.TeamScoreException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameResultServiceImpl implements GameResultService {

    private static final Logger log = LoggerFactory.getLogger(GameResultServiceImpl.class);
    private static final String CAPTAIN_OR_ADMIN = "LEAGUE_CAPTAIN_OR_ADMIN";
    private static final String ADMIN = "LEAGUE_ADMIN";

    private final GameRepository gameRepository;
    private final GameResultRepository gameResultRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeagueRepository leagueRepository;
    private final GameOutcomeService gameOutcomeService;
    private final ParticipantMetadataService participantMetadataService;
    private final LeaguePermissionContext permissionContext;
    private final LeaguePrincipalAttributes principalAttributes;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameLifecycleService gameLifecycleService;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameEventPublisher gameEventPublisher;
    private final LeagueService leagueService;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    public GameResultServiceImpl(
            GameRepository gameRepository,
            GameResultRepository gameResultRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeagueRepository leagueRepository,
            GameOutcomeService gameOutcomeService,
            ParticipantMetadataService participantMetadataService,
            LeaguePermissionContext permissionContext,
            LeaguePrincipalAttributes principalAttributes,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher,
            LeagueGameReadGate leagueGameReadGate,
            GameLifecycleService gameLifecycleService,
            GameResultAuditRepository gameResultAuditRepository,
            GameEventPublisher gameEventPublisher,
            LeagueService leagueService,
            OwnerArchiveGate ownerArchiveGate) {
        this.gameRepository = gameRepository;
        this.gameResultRepository = gameResultRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.leagueRepository = leagueRepository;
        this.gameOutcomeService = gameOutcomeService;
        this.participantMetadataService = participantMetadataService;
        this.permissionContext = permissionContext;
        this.principalAttributes = principalAttributes;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameLifecycleService = gameLifecycleService;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameEventPublisher = gameEventPublisher;
        this.leagueService = leagueService;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public GameResult report(Long gameId, PlaygroundPrincipal principal) {
        // Lock order is league -> game -> game_result; the read gate's load then returns this same managed instance.
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game locked = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(locked);
        Game game = leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.REPORT,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }
        GameResult existing = requireReportable(game);
        return doReport(game, league, principal, existing);
    }

    @Override
    @Transactional
    public GameResult reportWithScore(Long gameId, ReportWithScoreInput scores, PlaygroundPrincipal principal) {
        // Lock order is league -> game -> game_result; the read gate's load then returns this same managed instance.
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game locked = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(locked);
        Game game = leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.REPORT,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }
        GameResult existing = requireReportable(game);
        if (scores.sport() != game.getSportType()) {
            throw new ScoreValidationException(
                    ScoreErrorCode.SPORT_MISMATCH,
                    "Score input sport " + scores.sport() + " does not match game sport " + game.getSportType());
        }

        List<ReportWithScoreInput.TeamScore> teamScores = scores.teamScores();
        if (teamScores == null || teamScores.size() != 2) {
            throw new ScoreValidationException(
                    ScoreErrorCode.WRONG_TEAM_COUNT,
                    "Expected exactly 2 team-score entries, got " + (teamScores == null ? 0 : teamScores.size()));
        }

        Set<Long> gameTeamInstanceIds = new HashSet<>();
        for (TeamInstance ti : teamInstances) {
            gameTeamInstanceIds.add(ti.getId());
        }

        // Validate (negative / duplicate / not-on-game) and write metadata in a single pass.
        Set<Long> seenTeamInstanceIds = new HashSet<>();
        for (ReportWithScoreInput.TeamScore entry : teamScores) {
            if (entry.value() < 0) {
                throw new TeamScoreException(
                        ScoreErrorCode.NEGATIVE_SCORE,
                        entry.teamInstanceId(),
                        "Score value cannot be negative for team_instance " + entry.teamInstanceId());
            }
            if (!seenTeamInstanceIds.add(entry.teamInstanceId())) {
                throw new TeamScoreException(
                        ScoreErrorCode.DUPLICATE_TEAM,
                        entry.teamInstanceId(),
                        "team_instance " + entry.teamInstanceId() + " appears more than once");
            }
            if (!gameTeamInstanceIds.contains(entry.teamInstanceId())) {
                throw new TeamScoreException(
                        ScoreErrorCode.TEAM_NOT_ON_GAME,
                        entry.teamInstanceId(),
                        "team_instance " + entry.teamInstanceId() + " does not belong to game " + gameId);
            }
            participantMetadataService.updateTeamAggregateScore(entry.teamInstanceId(), scores.sport(), entry.value());
        }

        // Share the same lock + winner derivation + event publish as report().
        return doReport(game, league, principal, existing);
    }

    /**
     * Callers have already run the {@code REPORT} authorization check and {@link #requireReportable}, before any
     * score write; {@code existing} is the locked unconfirmed row that check returned, or null.
     */
    private GameResult doReport(Game game, League league, PlaygroundPrincipal principal, GameResult existing) {
        Long gameId = game.getId();
        GameResult result = existing;
        if (result == null) {
            result = new GameResult();
            result.setId(gameId);
        }

        if (gameOutcomeService.getGameWinner(gameId).isEmpty()) {
            throw new ScoreNotEnteredException(gameId);
        }

        Instant now = Instant.now();
        result.setReportedById(principal.id());
        result.setReportedAt(now);
        // Re-report clears any prior unconfirmed report state — keeps the row consistent.
        result.setConfirmedById(null);
        result.setConfirmedAt(null);
        GameResult saved = gameResultRepository.save(result);

        eventPublisher.publishEvent(new GameResultReportedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        gameEventPublisher.publishResultChanged(gameId);
        log.debug("Reported result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    @Override
    @Transactional
    public ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal) {
        // Lock order is league -> game -> game_result -> team_instance; every check below re-runs under the locks.
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.CONFIRM,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        // Pessimistic write lock: serialises against a concurrent dispute() (which deletes the row)
        // and a concurrent re-report — confirm reads, mutates, and writes a single row, and we want
        // any other writer for that row to wait its turn rather than racing.
        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        // A forfeit row is confirmed by construction, so the terminal statuses are answered before the confirmed
        // check; FINALIZED is not, since a second confirm on a finalized game must report AlreadyConfirmed.
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.isReportableStatus(game.getGameStatus())) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (Objects.equals(result.getReportedById(), principal.id()) && !isLeagueAdmin(principal, league)) {
            throw new SelfConfirmBlockedException(gameId, principal.id());
        }
        // Scores stay editable between report and confirm, so the winner is derived again now.
        if (gameOutcomeService.getGameWinner(gameId).isEmpty()) {
            throw new ScoreNotEnteredException(gameId);
        }

        Instant now = Instant.now();
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        GameResult saved = gameResultRepository.save(result);
        Game finalized = gameLifecycleService.finalizeForConfirmedResult(gameId);

        eventPublisher.publishEvent(
                new GameResultConfirmedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        log.debug("Confirmed result for game {} by user {}", gameId, principal.id());
        return new ConfirmedGameResult(saved, finalized);
    }

    @Override
    @Transactional
    public Game dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        // Lock order is league -> game -> game_result; every check below re-runs under the locks.
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.DISPUTE,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        // Authorize and check the archive first, then consume the per-(game, user) bucket — a non-member's
        // misclicks, or a refused dispute on an archived league, shouldn't burn their dispute quota for that game.
        rateLimiter.tryConsumeOrThrow("disputeGameResult:" + gameId + ":" + principal.id(), 1);

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        // A forfeit row is confirmed by construction, so the terminal statuses are answered before the confirmed
        // check; FINALIZED is not, since a confirmed result on a FINALIZED game must report AlreadyConfirmed.
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.canDispute(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = gameOutcomeService.getGameWinner(gameId).orElse(null);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.DISPUTE,
                principal.id(),
                note,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(result, winnerTeamInstanceId)));
        Long reportedById = result.getReportedById();
        gameResultRepository.delete(result);

        eventPublisher.publishEvent(
                new GameResultDisputedEvent(gameId, league.getId(), principal.id(), reportedById, note));
        gameEventPublisher.publishResultChanged(gameId);
        log.debug("Disputed result for game {} by user {}", gameId, principal.id());
        return game;
    }

    @Override
    @Transactional
    public Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal) {
        // Lock order is league -> game -> game_result; every check below re-runs under the locks.
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.VOID,
                ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        if (result.getConfirmedAt() == null) {
            throw new GameResultNotConfirmedException(gameId);
        }
        if (!GameResultStateRules.canVoid(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = gameOutcomeService.getGameWinner(gameId).orElse(null);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.VOID,
                principal.id(),
                reason,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(result, winnerTeamInstanceId)));
        gameResultRepository.delete(result);
        // The row must be gone before unfinalize: the finalization hook then finds nothing to audit or clear,
        // so a void leaves exactly one audit row (VOID).
        gameResultRepository.flush();
        Game unfinalized = gameLifecycleService.unfinalizeForVoidedResult(gameId, principal.id());

        List<Long> sourceLeagueTeamIds = teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
        // gameEvents gets its push from unfinalizeForVoidedResult (GameResultsUnfinalizedEvent), not from here.
        eventPublisher.publishEvent(new GameResultVoidedEvent(
                gameId, league.getId(), principal.id(), reason, winnerTeamInstanceId, sourceLeagueTeamIds));
        log.debug("Voided result for game {} by user {}", gameId, principal.id());
        return unfinalized;
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    /**
     * Rejects a report the game's state cannot take and returns the locked result row (null when none). A forfeit row
     * is confirmed by construction, so CANCELLED and FORFEITED are answered before the confirmed check; FINALIZED is
     * not, since a re-report on a confirm-finalized game must say AlreadyConfirmed. Any other status
     * {@link GameResultStateRules#isReportableStatus} refuses (an owner-finalized game) is not reportable. The
     * pessimistic row lock serialises against a concurrent confirm() so a re-report cannot wipe an already-committed
     * confirmation by overwriting confirmedAt to null.
     */
    private GameResult requireReportable(Game game) {
        GameStatus status = game.getGameStatus();
        if (status == GameStatus.CANCELLED || status == GameStatus.FORFEITED) {
            throw new GameNotReportableException(game.getId(), status);
        }
        GameResult existing =
                gameResultRepository.findWithLockById(game.getId()).orElse(null);
        if (existing != null && existing.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(game.getId());
        }
        if (!GameResultStateRules.isReportableStatus(status)) {
            throw new GameNotReportableException(game.getId(), status);
        }
        return existing;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueGameCapabilities> leagueGameCapabilities(Set<Long> gameIds, PlaygroundPrincipal principal) {
        Map<Long, LeagueGameCapabilities> out = new HashMap<>();
        if (principal == null) {
            for (Long gameId : gameIds) {
                out.put(gameId, LeagueGameCapabilities.NONE);
            }
            return out;
        }
        // Single-flight per game id: the six GameViewerCan league fields can run concurrently, so the first caller to
        // install a game's future computes it (all of its missing ids in one batch) and every other caller joins that
        // future. Computing completes the futures before this thread waits on anyone else's, so no wait cycle exists.
        ConcurrentMap<Long, CompletableFuture<LeagueGameCapabilities>> memo =
                principal.getAttribute(LeaguePrincipalAttributes.ATTR_LEAGUE_GAME_CAPABILITIES, ConcurrentHashMap::new);
        Map<Long, CompletableFuture<LeagueGameCapabilities>> owned = new HashMap<>();
        Map<Long, CompletableFuture<LeagueGameCapabilities>> awaited = new HashMap<>();
        for (Long gameId : gameIds) {
            CompletableFuture<LeagueGameCapabilities> mine = new CompletableFuture<>();
            CompletableFuture<LeagueGameCapabilities> existing = memo.putIfAbsent(gameId, mine);
            if (existing == null) {
                owned.put(gameId, mine);
            } else {
                awaited.put(gameId, existing);
            }
        }
        if (!owned.isEmpty()) {
            try {
                Map<Long, LeagueGameCapabilities> computed = computeLeagueGameCapabilities(owned.keySet(), principal);
                for (Map.Entry<Long, CompletableFuture<LeagueGameCapabilities>> entry : owned.entrySet()) {
                    LeagueGameCapabilities capabilities =
                            computed.getOrDefault(entry.getKey(), LeagueGameCapabilities.NONE);
                    entry.getValue().complete(capabilities);
                    out.put(entry.getKey(), capabilities);
                }
            } catch (Throwable e) {
                // Release the waiters and drop the failed entries so a later lookup recomputes. Throwable, not just
                // RuntimeException: an Error would otherwise leave every waiter blocked in join().
                for (Map.Entry<Long, CompletableFuture<LeagueGameCapabilities>> entry : owned.entrySet()) {
                    memo.remove(entry.getKey(), entry.getValue());
                    entry.getValue().completeExceptionally(e);
                }
                throw e;
            }
        }
        for (Map.Entry<Long, CompletableFuture<LeagueGameCapabilities>> entry : awaited.entrySet()) {
            try {
                out.put(entry.getKey(), entry.getValue().join());
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException cause) {
                    throw cause;
                }
                if (e.getCause() instanceof Error cause) {
                    throw cause;
                }
                throw e;
            }
        }
        return out;
    }

    private Map<Long, LeagueGameCapabilities> computeLeagueGameCapabilities(
            Set<Long> gameIds, PlaygroundPrincipal principal) {
        Map<Long, LeagueGameCapabilities> out = new HashMap<>();
        Map<Long, Game> leagueGames = new HashMap<>();
        Set<Long> leagueIds = new HashSet<>();
        for (Game game : gameRepository.findAllById(gameIds)) {
            if (game.getLeagueId() == null) {
                out.put(game.getId(), LeagueGameCapabilities.NONE);
            } else {
                leagueGames.put(game.getId(), game);
                leagueIds.add(game.getLeagueId());
            }
        }
        if (leagueGames.isEmpty()) {
            return out;
        }

        // An unreadable league is treated as no league, so no flag reveals it. This mirrors the read gate the
        // mutations run first (LeagueGameReadGate). An archived league offers no action either: its competition
        // writes are refused. This unlocked status is display only; the mutations decide under the league lock.
        Set<Long> readableLeagueIds = leagueService.readableLeagueIds(leagueIds, principal);
        Map<Long, League> leaguesById = new HashMap<>();
        for (League league : leagueRepository.findAllById(readableLeagueIds)) {
            leaguesById.put(league.getId(), league);
        }
        Map<Long, Game> readableGames = new HashMap<>();
        for (Game game : leagueGames.values()) {
            League league = leaguesById.get(game.getLeagueId());
            if (league != null && league.getStatus() != LeagueStatus.ARCHIVED) {
                readableGames.put(game.getId(), game);
            } else {
                out.put(game.getId(), LeagueGameCapabilities.NONE);
            }
        }
        if (readableGames.isEmpty()) {
            return out;
        }

        Map<Long, GameResult> rowsByGameId = new HashMap<>();
        for (GameResult row : gameResultRepository.findAllByIdIn(readableGames.keySet())) {
            rowsByGameId.put(row.getId(), row);
        }
        Map<Long, List<Long>> sourceTeamIdsByGameId = new HashMap<>();
        for (TeamInstance teamInstance : teamInstanceRepository.findByGame_IdIn(readableGames.keySet())) {
            if (teamInstance.getSourceTeamId() != null) {
                sourceTeamIdsByGameId
                        .computeIfAbsent(teamInstance.getGame().getId(), _ -> new ArrayList<>())
                        .add(teamInstance.getSourceTeamId());
            }
        }

        // One game_result resource per game and one league resource per league, all in a single batch.
        List<PermissionActionsOnResource> requests = new ArrayList<>();
        Map<Long, PermissionResource> gameResourcesById = new HashMap<>();
        Map<Long, PermissionResource> leagueResourcesById = new HashMap<>();
        for (Game game : readableGames.values()) {
            League league = leaguesById.get(game.getLeagueId());
            PermissionResource gameResource = permissionContext.gameResultResource(
                    game.getId(), league, sourceTeamIdsByGameId.getOrDefault(game.getId(), List.of()));
            gameResourcesById.put(game.getId(), gameResource);
            requests.add(new PermissionActionsOnResource(
                    gameResource,
                    PlaygroundResourceAction.REPORT,
                    PlaygroundResourceAction.CONFIRM,
                    PlaygroundResourceAction.DISPUTE,
                    PlaygroundResourceAction.VOID));
            if (!leagueResourcesById.containsKey(league.getId())) {
                PermissionResource leagueResource = permissionContext.leagueResource(league);
                leagueResourcesById.put(league.getId(), leagueResource);
                requests.add(new PermissionActionsOnResource(leagueResource, PlaygroundResourceAction.UPDATE));
            }
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed =
                permissionContext.isAllowedMany(principal, requests);

        // confirm() also refuses a result whose winner cannot be derived (tied or missing scores).
        Set<Long> confirmCandidateIds = new HashSet<>();
        for (Game game : readableGames.values()) {
            if (GameResultStateRules.canConfirm(game.getGameStatus(), rowsByGameId.get(game.getId()))) {
                confirmCandidateIds.add(game.getId());
            }
        }
        Map<Long, Optional<Long>> winnersByGameId =
                confirmCandidateIds.isEmpty() ? Map.of() : gameOutcomeService.getGameWinners(confirmCandidateIds);

        for (Game game : readableGames.values()) {
            Long gameId = game.getId();
            League league = leaguesById.get(game.getLeagueId());
            GameStatus status = game.getGameStatus();
            GameResult row = rowsByGameId.get(gameId);
            Map<PlaygroundResourceAction, Boolean> gameVerdicts =
                    allowed.getOrDefault(gameResourcesById.get(gameId), Map.of());
            boolean leagueUpdate =
                    Boolean.TRUE.equals(allowed.getOrDefault(leagueResourcesById.get(league.getId()), Map.of())
                            .get(PlaygroundResourceAction.UPDATE));

            boolean report = isAllowed(gameVerdicts, PlaygroundResourceAction.REPORT)
                    && GameResultStateRules.canReport(status, row);
            // Mirrors confirm(): a reporter may not confirm their own report unless they are a league admin.
            boolean confirm = isAllowed(gameVerdicts, PlaygroundResourceAction.CONFIRM)
                    && GameResultStateRules.canConfirm(status, row)
                    && (!Objects.equals(row.getReportedById(), principal.id()) || isLeagueAdmin(principal, league))
                    && winnersByGameId.getOrDefault(gameId, Optional.empty()).isPresent();
            boolean dispute = isAllowed(gameVerdicts, PlaygroundResourceAction.DISPUTE)
                    && GameResultStateRules.canDispute(status, row);
            boolean voided =
                    isAllowed(gameVerdicts, PlaygroundResourceAction.VOID) && GameResultStateRules.canVoid(status, row);
            boolean reschedule = leagueUpdate && GameResultStateRules.canReschedule(status);
            boolean forfeit = leagueUpdate && GameResultStateRules.canForfeit(status, row);
            out.put(gameId, new LeagueGameCapabilities(report, confirm, dispute, voided, reschedule, forfeit));
        }
        return out;
    }

    private static boolean isAllowed(Map<PlaygroundResourceAction, Boolean> verdicts, PlaygroundResourceAction action) {
        return Boolean.TRUE.equals(verdicts.get(action));
    }

    /**
     * Runs the Cerbos check and translates a denial into a typed {@link
     * InsufficientLeagueRoleException} (carrying the leagueId) so the controller maps it to the
     * {@code InsufficientLeagueRoleError} union member, instead of a raw {@code AccessDeniedException}
     * escaping as a top-level FORBIDDEN error outside the result union.
     */
    private void assertGameResultAllowed(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            Long leagueId,
            PlaygroundResourceAction action,
            String requiredRole) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(leagueId, requiredRole);
        }
    }

    private boolean isLeagueAdmin(PlaygroundPrincipal principal, League league) {
        Set<Long> orgAdminIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS,
                () -> principalAttributes.loadOrgAdminIds(principal.id()));
        if (orgAdminIds.contains(league.getOrganizationId())) {
            return true;
        }
        Map<Long, LeagueRole> roles = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> principalAttributes.loadLeagueRoles(principal.id()));
        return LeagueRole.ADMIN == roles.get(league.getId());
    }

    private PermissionResource gameResultResource(Long gameId, League league, List<TeamInstance> teamInstances) {
        // teamIds: LeagueTeam.id values (via TeamInstance.sourceTeamId), enabling the
        // team_captain_for_game derived role to match against principal.captainOfLeagueTeamIds.
        List<Long> sourceTeamIds = teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
        return permissionContext.gameResultResource(gameId, league, sourceTeamIds);
    }
}
