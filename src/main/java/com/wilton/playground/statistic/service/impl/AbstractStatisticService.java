package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.assertBatchPermitted;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.dto.AbstractStatisticSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;

public abstract class AbstractStatisticService<T extends AbstractStatistic, S extends AbstractStatisticSaveRequest> {
    protected final String resourceName;
    protected final SportType sportType;
    protected final PermissionService permissionService;
    protected final GameService gameService;
    protected final PlayerRepository playerRepository;
    protected final GameParticipantService gameParticipantService;
    protected final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    protected final BlockedUserContext blockedUserContext;
    protected final GameOwnershipResolver gameOwnershipResolver;

    protected AbstractStatisticService(
            String resourceName,
            SportType sportType,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            BlockedUserContext blockedUserContext,
            GameOwnershipResolver gameOwnershipResolver) {
        this.resourceName = resourceName;
        this.sportType = sportType;
        this.gameService = gameService;
        this.playerRepository = playerRepository;
        this.gameParticipantService = gameParticipantService;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.blockedUserContext = blockedUserContext;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    protected Window<T> getStatistics(
            Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return Window.from(Collections.emptyList(), item -> ScrollPosition.offset());
        }

        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, resourceName, "read");
        QueryPlanResult<T> result = JpaQueryPlanAdapter.toSpecification(plan, Map.of());

        return switch (result) {
            case QueryPlanResult.AlwaysDenied<?> denied ->
                Window.from(Collections.emptyList(), ignored -> ScrollPosition.offset(), false);
            case QueryPlanResult.AlwaysAllowed<?> allowed -> fetchFromDb(gameIds, playerIds, scrollable);
            case QueryPlanResult.Conditional<?> conditional ->
                throw new IllegalStateException("Unexpected CONDITIONAL plan result for " + resourceName + " READ. "
                        + "Statistic policies should produce ALWAYS_ALLOWED for read.");
        };
    }

    protected List<T> convertSaveRequestsToEntities(Set<S> saveRequests, PlaygroundPrincipal principal) {
        // 1. Pre-fetch Data
        Set<Long> gameIds = new HashSet<>();
        Map<Long, Player> playerProxyMap = new HashMap<>();
        Set<StatisticEntityId> idsToFind = new HashSet<>();
        Map<Long, Set<Long>> gameIdToPlayerIds = new HashMap<>();

        for (S saveRequest : saveRequests) {
            gameIds.add(saveRequest.getGameId());
            playerProxyMap.put(saveRequest.getPlayerId(), playerRepository.getReferenceById(saveRequest.getPlayerId()));
            idsToFind.add(new StatisticEntityId(saveRequest.getPlayerId(), saveRequest.getGameId()));
            gameIdToPlayerIds
                    .computeIfAbsent(saveRequest.getGameId(), gameId -> new HashSet<>())
                    .add(saveRequest.getPlayerId());
        }
        Map<Long, Game> gameMap = getGamesAndValidateType(gameIds, sportType, principal);

        Map<StatisticEntityId, T> existingEntities = findAllByGameAndPlayerIdPairs(idsToFind).stream()
                .collect(Collectors.toMap(
                        entity -> new StatisticEntityId(
                                entity.getPlayer().getId(), entity.getGame().getId()),
                        Function.identity()));

        // Resolve participant user IDs per game (one query per unique game, cached in map)
        Map<Long, Set<String>> gameIdToParticipantUserIds = new HashMap<>();
        for (Long gameId : gameIds) {
            gameIdToParticipantUserIds.put(gameId, gameParticipantUserIdResolver.resolveParticipantUserIds(gameId));
        }

        // Pre-resolve game ownership per unique game (avoids N+1 in per-row enricher)
        Map<Long, GameOwnershipResolver.GameOwnership> gameIdToOwnership = new HashMap<>();
        for (Long gameId : gameIds) {
            gameIdToOwnership.put(gameId, gameOwnershipResolver.resolve(gameId));
        }

        // Resolve player -> user ID mapping for target_player_user_id
        Set<Long> allPlayerIds = saveRequests.stream().map(S::getPlayerId).collect(Collectors.toSet());
        var s = Scrollable.ofSize(allPlayerIds.size());
        Map<Long, String> playerIdToUserId =
                playerRepository.findWithUserByIdIn(allPlayerIds, s.position(), s.limit(), s.sort()).stream()
                        .filter(p -> p.getPlaygroundUser() != null)
                        .collect(Collectors.toMap(
                                Player::getId, p -> p.getPlaygroundUser().getId()));

        // 2. Validate that all players are actually in the games
        for (Map.Entry<Long, Set<Long>> entry : gameIdToPlayerIds.entrySet()) {
            Map<Long, Boolean> arePlayersInGame =
                    gameParticipantService.arePlayersInGame(entry.getValue(), entry.getKey(), principal);
            for (Map.Entry<Long, Boolean> isPlayerPresent : arePlayersInGame.entrySet()) {
                if (!isPlayerPresent.getValue()) {
                    throw new IllegalArgumentException(
                            "Player " + isPlayerPresent.getKey() + " is not in Game " + entry.getKey());
                }
            }
        }

        // 3. Validate & Prepare Saves — perform individual Cerbos checks with full enricher
        List<T> toSave = new ArrayList<>();

        for (S req : saveRequests) {
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            T existingEntity = existingEntities.get(id);
            boolean isUpdate = existingEntity != null;
            PlaygroundResourceAction requiredAction =
                    isUpdate ? PlaygroundResourceAction.UPDATE : PlaygroundResourceAction.CREATE;

            Game game = gameMap.get(req.getGameId());
            Set<String> participantUserIds = gameIdToParticipantUserIds.get(req.getGameId());
            var ownership = gameIdToOwnership.get(req.getGameId());
            String targetPlayerUserId = playerIdToUserId.get(req.getPlayerId());

            ResourceAttributeEnricher enricher =
                    statisticEnricher(game, ownership, participantUserIds, targetPlayerUserId);

            canUserPerformActionStrict(
                    permissionService, principal, resourceName, existingEntity, requiredAction, enricher);

            T entity = isUpdate
                    ? updateStatisticEntity(existingEntity, req)
                    : createNewStatisticEntity(
                            req, gameMap.get(req.getGameId()), playerProxyMap.get(req.getPlayerId()));
            toSave.add(entity);
        }
        return toSave;
    }

    protected List<T> deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return List.of();
        }

        Limit batchLimit = Limit.of(100);
        Sort stableSort = Sort.by("game.id", "player.id");
        Scrollable scrollable = new Scrollable(ScrollPosition.keyset(), batchLimit, stableSort);

        List<T> deletedEntities = new ArrayList<>();

        while (true) {
            // We use .keyset() (start) repeatedly because we are deleting the items we just found.
            Window<T> window = fetchFromDb(gameIds, playerIds, scrollable);

            if (window.isEmpty()) {
                break;
            }

            // Pre-resolve per unique game in this page
            Map<Long, GameOwnershipResolver.GameOwnership> ownershipMap = new HashMap<>();
            Map<Long, Set<String>> participantMap = new HashMap<>();
            for (T entity : window.getContent()) {
                Long gid = entity.getGame().getId();
                ownershipMap.computeIfAbsent(gid, gameOwnershipResolver::resolve);
                participantMap.computeIfAbsent(gid, gameParticipantUserIdResolver::resolveParticipantUserIds);
            }

            assertBatchPermitted(
                    permissionService,
                    principal,
                    resourceName,
                    window.getContent(),
                    PlaygroundResourceAction.DELETE,
                    entity -> {
                        Game game = entity.getGame();
                        var ownership = ownershipMap.get(game.getId());
                        Set<String> participantUserIds = participantMap.get(game.getId());
                        Player player = entity.getPlayer();
                        String targetPlayerUserId = (player != null && player.getPlaygroundUser() != null)
                                ? player.getPlaygroundUser().getId()
                                : null;
                        return statisticEnricher(game, ownership, participantUserIds, targetPlayerUserId);
                    },
                    "User is not authorized to delete one or more statistics");

            List<Long> idsToDelete = window.getContent().stream().map(T::getId).toList();
            deletedEntities.addAll(window.getContent());
            deleteEntities(idsToDelete);
        }

        return deletedEntities;
    }

    private ResourceAttributeEnricher statisticEnricher(
            Game game,
            GameOwnershipResolver.GameOwnership ownership,
            Set<String> participantUserIds,
            String targetPlayerUserId) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("game_owner_id", PermissionAttribute.stringValue(ownership.ownerId()));
            attrs.put(
                    "game_editor_ids",
                    PermissionAttribute.listValue(ownership.editorIds().stream()
                            .map(PermissionAttribute::stringValue)
                            .toList()));
            attrs.put(
                    "game_participant_ids",
                    PermissionAttribute.listValue(participantUserIds.stream()
                            .map(PermissionAttribute::stringValue)
                            .toList()));
            attrs.put("results_finalized", PermissionAttribute.boolValue(game.isResultsFinalized()));
            attrs.put(
                    "stat_entry_mode",
                    PermissionAttribute.stringValue(game.getStatEntryMode().name()));
            if (targetPlayerUserId != null) {
                attrs.put("target_player_user_id", PermissionAttribute.stringValue(targetPlayerUserId));
            }
            return attrs;
        };
    }

    private Map<Long, Game> getGamesAndValidateType(
            Set<Long> gameIds, SportType sportType, PlaygroundPrincipal principal) {
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, Game> gameMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, new Scrollable(position, limit, sort), principal);
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
            window.stream().forEach(game -> gameMap.put(game.getId(), game));
        } while (hasNext);

        // Validate all requested IDs exist and are valid types
        for (Long id : gameIds) {
            Game game = gameMap.get(id);
            if (game == null) {
                throw new ResourceNotFoundException("game", "id", id);
            }
            if (sportType != game.getSportType()) {
                throw new InvalidSportTypeException(sportType, game.getSportType());
            }
        }
        return gameMap;
    }

    protected Specification<T> gameAndPlayerPairSpec(Set<StatisticEntityId> pairs) {
        return (root, query, cb) -> {
            if (CollectionUtils.isEmpty(pairs)) {
                return cb.conjunction();
            }

            Predicate[] predicates = pairs.stream()
                    .map(pair -> cb.and(
                            cb.equal(root.get("game").get("id"), pair.gameId()),
                            cb.equal(root.get("player").get("id"), pair.playerId())))
                    .toArray(Predicate[]::new);

            return cb.or(predicates);
        };
    }

    protected abstract T createNewStatisticEntity(S req, Game game, Player player);

    protected abstract T updateStatisticEntity(T entity, S req);

    protected abstract List<T> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind);

    protected abstract void deleteEntities(List<Long> ids);

    protected abstract Window<T> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable);
}
