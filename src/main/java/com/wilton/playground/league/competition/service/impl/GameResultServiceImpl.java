package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.ScoreValidationException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.exception.TeamScoreException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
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
public class GameResultServiceImpl implements GameResultService {

    private static final Logger log = LoggerFactory.getLogger(GameResultServiceImpl.class);

    static final String GAME_RESULT_RESOURCE_KIND = "game_result";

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
            ApplicationEventPublisher eventPublisher) {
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
    }

    @Override
    @Transactional
    public GameResult report(Long gameId, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        League league = requireLeague(game.getLeagueId());
        permissionContext.assertAllowed(
                principal, gameResultResource(gameId, game, league), PlaygroundResourceAction.REPORT);

        // Pessimistic write lock: serialises against a concurrent confirm() on the same row so a
        // re-report cannot wipe an already-committed confirmation by overwriting confirmedAt to null.
        GameResult result = gameResultRepository.findWithLockById(gameId).orElseGet(() -> {
            GameResult fresh = new GameResult();
            fresh.setId(gameId);
            return fresh;
        });
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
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
        log.debug("Reported result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    @Override
    @Transactional
    public GameResult reportWithScore(Long gameId, ReportWithScoreInput scores, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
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
        }

        Set<Long> gameTeamInstanceIds = teamInstanceRepository.findByGame_IdIn(List.of(gameId)).stream()
                .map(TeamInstance::getId)
                .collect(Collectors.toSet());
        for (ReportWithScoreInput.TeamScore entry : teamScores) {
            if (!gameTeamInstanceIds.contains(entry.teamInstanceId())) {
                throw new TeamScoreException(
                        ScoreErrorCode.TEAM_NOT_ON_GAME,
                        entry.teamInstanceId(),
                        "team_instance " + entry.teamInstanceId() + " does not belong to game " + gameId);
            }
        }

        for (ReportWithScoreInput.TeamScore entry : teamScores) {
            participantMetadataService.updateTeamAggregateScore(entry.teamInstanceId(), scores.sport(), entry.value());
        }

        // Delegate to report() so we share its Cerbos check, pessimistic lock, winner derivation,
        // confirmed-overwrite guard, and event publication. The score writes above already share
        // this @Transactional, so a downstream failure (e.g. ScoreNotEnteredException — which
        // would only happen for equal-score draws on non-draw sports) rolls everything back.
        return report(gameId, principal);
    }

    @Override
    @Transactional
    public GameResult confirm(Long gameId, PlaygroundPrincipal principal) {
        Game game = requireLeagueGame(gameId);
        League league = requireLeague(game.getLeagueId());
        permissionContext.assertAllowed(
                principal, gameResultResource(gameId, game, league), PlaygroundResourceAction.CONFIRM);

        GameResult result =
                gameResultRepository.findById(gameId).orElseThrow(() -> new GameResultNotReportedException(gameId));
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (Objects.equals(result.getReportedById(), principal.id()) && !isLeagueAdmin(principal, league)) {
            throw new SelfConfirmBlockedException(gameId, principal.id());
        }

        Instant now = Instant.now();
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        GameResult saved = gameResultRepository.save(result);

        eventPublisher.publishEvent(
                new GameResultConfirmedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        log.debug("Confirmed result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    @Override
    @Transactional
    public void dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        rateLimiter.tryConsumeOrThrow("disputeGameResult:" + gameId + ":" + principal.id(), 1);

        Game game = requireLeagueGame(gameId);
        League league = requireLeague(game.getLeagueId());
        permissionContext.assertAllowed(
                principal, gameResultResource(gameId, game, league), PlaygroundResourceAction.DISPUTE);

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        gameResultRepository.delete(result);

        eventPublisher.publishEvent(new GameResultDisputedEvent(gameId, league.getId(), principal.id(), note));
        log.debug("Disputed result for game {} by user {}", gameId, principal.id());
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

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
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

    private PermissionResource gameResultResource(Long gameId, Game game, League league) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put(
                "leagueVisibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));

        // teamIds: LeagueTeam.id values (via TeamInstance.sourceTeamId), enabling the
        // team_captain_for_game derived role to match against principal.captainOfLeagueTeamIds.
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        List<PermissionAttribute> sourceTeamIds = teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .map(id -> PermissionAttribute.stringValue(id.toString()))
                .toList();
        attrs.put("teamIds", PermissionAttribute.listValue(sourceTeamIds));

        return PermissionResource.builder()
                .kind(GAME_RESULT_RESOURCE_KIND)
                .id(gameId.toString())
                .attributes(attrs)
                .build();
    }
}
