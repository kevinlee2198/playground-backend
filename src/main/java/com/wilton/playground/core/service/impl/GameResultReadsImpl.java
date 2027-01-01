package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameChangeRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameResultReads;
import com.wilton.playground.core.service.dto.ShownGameChange;
import com.wilton.playground.core.service.dto.WaitingScore;
import com.wilton.playground.user.service.PersonDisplay;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameResultReadsImpl implements GameResultReads {

    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameResultRepository gameResultRepository;
    private final GameChangeRepository gameChangeRepository;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;

    @Autowired
    GameResultReadsImpl(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameResultRepository gameResultRepository,
            GameChangeRepository gameChangeRepository,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameResultRepository = gameResultRepository;
        this.gameChangeRepository = gameChangeRepository;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, WaitingScore> waitingScores(Collection<Long> gameIds, PlaygroundPrincipal viewer) {
        Map<Long, GameResult> waitingBySideId = gameIds.isEmpty()
                ? Map.of()
                : gameResultRepository.findAllByIdIn(gameIds).stream()
                        .filter(GameResult::isWaiting)
                        .collect(Collectors.toMap(GameResult::getReportedSideId, Function.identity()));
        if (waitingBySideId.isEmpty()) {
            return Map.of();
        }
        List<GameSide> senders = gameSideRepository.findByIdIn(waitingBySideId.keySet());
        Set<Long> seen = gamesWhoseWaitingScoreIsSeen(senders, viewer);
        Map<Long, WaitingScore> scores = new HashMap<>();
        for (GameSide sender : senders) {
            Long gameId = sender.getGame().getId();
            if (seen.contains(gameId)) {
                scores.put(
                        gameId,
                        new WaitingScore(
                                sender, waitingBySideId.get(sender.getId()).wasObjectedTo()));
            }
        }
        return scores;
    }

    private Set<Long> gamesWhoseWaitingScoreIsSeen(List<GameSide> senders, PlaygroundPrincipal viewer) {
        Map<Long, Long> leagueIds = senders.stream()
                .collect(Collectors.toMap(
                        side -> side.getGame().getId(), side -> side.getGame().getLeagueId()));
        Map<Long, List<Long>> teamIds = leagueTeamIdsByGameId(leagueIds.keySet());
        Map<Long, PermissionResource> resources = new HashMap<>();
        leagueIds.forEach((gameId, leagueId) -> resources.put(
                gameId,
                resultOf(
                        gameId,
                        ResourceAttributeEnrichers.withGameScope(Map::of, null, leagueId),
                        teamIds.getOrDefault(gameId, List.of()))));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                gamePermissionPrincipals.buildWithLeagueTeams(viewer),
                resources.values().stream()
                        .map(result -> new PermissionActionsOnResource(result, PlaygroundResourceAction.SEE_WAITING))
                        .toList());
        return resources.keySet().stream()
                .filter(gameId -> isAllowed(
                        PlaygroundResourceAction.SEE_WAITING, answers.getOrDefault(resources.get(gameId), Map.of())))
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ShownGameChange> changes(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal viewer, BlockedUserContext viewersBlocks) {
        Map<PlaygroundResourceAction, Boolean> answers = gameRepository.findAuthRowsByIdIn(Set.of(gameId)).stream()
                .map(row -> GameAuthScope.of(row, null))
                .map(game -> permissionService.hasPermission(
                        gamePermissionPrincipals.buildWithLeagueTeams(viewer),
                        new PermissionActionsOnResource(
                                historyOf(game),
                                PlaygroundResourceAction.SEE_CHANGES,
                                PlaygroundResourceAction.READ_NOTES)))
                .findFirst()
                .orElse(Map.of());
        if (!isAllowed(PlaygroundResourceAction.SEE_CHANGES, answers)) {
            return null;
        }
        boolean readsNotes = isAllowed(PlaygroundResourceAction.READ_NOTES, answers);
        return gameChangeRepository
                .findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort())
                .map(change -> shown(
                        change,
                        change.getNote() != null
                                && (readsNotes || viewer != null && viewer.id().equals(change.getByUserId()))
                                && !PersonDisplay.hides(change.getByUserId(), viewersBlocks)));
    }

    private PermissionResource historyOf(GameAuthScope game) {
        Long gameId = game.gameId();
        List<Long> athleteUserIds = gameAthleteRepository.findPlaceRowsByGameIdIn(Set.of(gameId)).stream()
                .filter(AthletePlaceRow::plays)
                .map(AthletePlaceRow::userId)
                .filter(Objects::nonNull)
                .toList();
        return resultOf(
                gameId,
                RosterResources.gameWithAthletes(game, gameOwnershipResolver.resolve(gameId), athleteUserIds),
                leagueTeamIdsByGameId(Set.of(gameId)).getOrDefault(gameId, List.of()));
    }

    private Map<Long, List<Long>> leagueTeamIdsByGameId(Set<Long> gameIds) {
        return gameSideRepository.findIdRowsByGameIdIn(gameIds).stream()
                .filter(side -> side.leagueTeamId() != null)
                .collect(Collectors.groupingBy(
                        SideIdRow::gameId, Collectors.mapping(SideIdRow::leagueTeamId, Collectors.toList())));
    }

    private static PermissionResource resultOf(
            Long gameId, ResourceAttributeEnricher game, List<Long> sideLeagueTeamIds) {
        return PermissionResource.builder()
                .kind("game_result")
                .id("game-" + gameId)
                .attributes(ResourceAttributeEnrichers.withSideLeagueTeams(game, sideLeagueTeamIds)
                        .enrich())
                .build();
    }

    private static boolean isAllowed(PlaygroundResourceAction action, Map<PlaygroundResourceAction, Boolean> answers) {
        return answers.getOrDefault(action, false);
    }

    private static ShownGameChange shown(GameChange change, boolean withNote) {
        return new ShownGameChange(
                change.getId(),
                change.getAction(),
                change.getByUserId(),
                change.getChangedAt(),
                change.getSideId(),
                change.getScoreBefore(),
                change.getScoreAfter(),
                withNote ? change.getNote() : null);
    }
}
