package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.assertBatchPermitted;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.dto.AbstractStatisticSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.util.CollectionUtils;

abstract class AbstractStatisticService<T extends AbstractStatistic, S extends AbstractStatisticSaveRequest> {
    private static final int MAX_ROWS = 200;

    protected final String resourceName;
    protected final SportType sportType;
    protected final PermissionService permissionService;
    protected final GameService gameService;
    protected final PlaygroundUserRepository playgroundUserRepository;
    protected final GameParticipantService gameParticipantService;
    protected final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    protected final GameOwnershipResolver gameOwnershipResolver;
    protected final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameWriteGate gameWriteGate;
    private final GameResultPresence gameResultPresence;
    private final AdvisoryLock advisoryLock;
    private final String rowsField;

    protected AbstractStatisticService(
            String resourceName,
            SportType sportType,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameResultPresence gameResultPresence,
            AdvisoryLock advisoryLock,
            String rowsField) {
        this.resourceName = resourceName;
        this.sportType = sportType;
        this.gameService = gameService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameParticipantService = gameParticipantService;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameWriteGate = gameWriteGate;
        this.gameResultPresence = gameResultPresence;
        this.advisoryLock = advisoryLock;
        this.rowsField = rowsField;
    }

    protected Window<T> getStatistics(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(userIds)) {
            return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset());
        }

        principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());

        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal, blockedUserIds);
        PlanResourcesResult statPlan = permissionService.planResources(permPrincipal, resourceName, "read");
        QueryPlanResult<T> statResult = JpaQueryPlanAdapter.toSpecification(statPlan, Map.of());

        return switch (statResult) {
            case QueryPlanResult.AlwaysDenied<?> _ ->
                Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            case QueryPlanResult.AlwaysAllowed<?> _ ->
                executeWithGameVisibility(
                        gameIds, userIds, scrollable, permPrincipal, blockedUserIds, linkGrantedGameIds);
            case QueryPlanResult.Conditional<?> _ ->
                throw new IllegalStateException("Unexpected CONDITIONAL plan result for " + resourceName + " READ. "
                        + "Statistic policies should produce ALWAYS_ALLOWED for read.");
        };
    }

    private Window<T> executeWithGameVisibility(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PermissionPrincipal permPrincipal,
            Set<Long> blockedUserIds,
            Set<Long> linkGrantedGameIds) {
        PlanResourcesResult gamePlan =
                permissionService.planResources(permPrincipal, GameVisibilityAttributeMaps.GAME_RESOURCE_NAME, "read");
        Map<String, AttributeMapping<T>> gameAttrMap =
                GameVisibilityAttributeMaps.forJpa(root -> root.get("game"), linkGrantedGameIds);
        QueryPlanResult<T> gameResult = JpaQueryPlanAdapter.toSpecification(gamePlan, gameAttrMap);

        Specification<T> spec = buildBaseSpec(gameIds, userIds);
        if (!blockedUserIds.isEmpty()) {
            spec = spec.and((root, _, cb) -> cb.not(root.get("user").get("id").in(blockedUserIds)));
        }

        switch (gameResult) {
            case QueryPlanResult.AlwaysDenied<?> _ -> {
                return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            }
            case QueryPlanResult.Conditional<T> c -> spec = spec.and(c.specification());
            case QueryPlanResult.AlwaysAllowed<?> _ -> {}
        }

        return getSpecificationExecutor()
                .findBy(
                        spec,
                        query -> query.sortBy(scrollable.sort())
                                .limit(scrollable.limit().max())
                                .scroll(scrollable.position()));
    }

    private Specification<T> buildBaseSpec(Set<Long> gameIds, Set<Long> userIds) {
        boolean hasGameIds = !CollectionUtils.isEmpty(gameIds);
        boolean hasUserIds = !CollectionUtils.isEmpty(userIds);

        if (hasGameIds && hasUserIds) {
            return (root, _, cb) -> cb.and(
                    root.get("game").get("id").in(gameIds),
                    root.get("user").get("id").in(userIds));
        } else if (hasUserIds) {
            return (root, _, _) -> root.get("user").get("id").in(userIds);
        } else {
            return (root, _, _) -> root.get("game").get("id").in(gameIds);
        }
    }

    protected T convertSaveRequestToEntity(
            S saveRequest, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return convertRowsToEntities(List.of(new SaveRow<>(saveRequest, "userId")), principal, blockedUserContext)
                .getFirst();
    }

    protected List<T> convertSaveRequestsToEntities(
            Collection<S> saveRequests, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        if (saveRequests.isEmpty()) {
            throw new InvalidInputException(rowsField, "NO_ROWS");
        }
        if (saveRequests.size() > MAX_ROWS) {
            throw new InvalidInputException(rowsField, "TOO_MANY_ROWS");
        }
        List<SaveRow<S>> rows = new ArrayList<>();
        for (S saveRequest : saveRequests) {
            rows.add(new SaveRow<>(saveRequest, "%s[%d].userId".formatted(rowsField, rows.size())));
        }
        return convertRowsToEntities(rows, principal, blockedUserContext);
    }

    private List<T> convertRowsToEntities(
            List<SaveRow<S>> rows, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = new HashSet<>();
        Map<Long, PlaygroundUser> userProxyMap = new HashMap<>();
        Set<StatisticEntityId> idsToFind = new HashSet<>();
        Map<Long, Set<Long>> gameIdToUserIds = new HashMap<>();

        for (SaveRow<S> row : rows) {
            Long gameId = row.request().getGameId();
            Long userId = row.request().getUserId();
            if (!idsToFind.add(new StatisticEntityId(userId, gameId))) {
                throw new InvalidInputException(row.field(), "DUPLICATE_PLAYER");
            }
            gameIds.add(gameId);
            userProxyMap.put(userId, playgroundUserRepository.getReferenceById(userId));
            gameIdToUserIds.computeIfAbsent(gameId, _ -> new HashSet<>()).add(userId);
        }
        List<S> saveRequests = rows.stream()
                .map(SaveRow::request)
                .sorted(Comparator.comparing(S::getGameId).thenComparing(S::getUserId))
                .toList();

        GameParentLock parentLock = gameWriteGate.lockParentsOf(gameIds);
        gameWriteGate.shareLockGames(gameIds);
        Set<Long> gameIdsWithResult = gameResultPresence.gameIdsWithResult(gameIds);
        advisoryLock.lock(saveRequests.stream()
                .map(req -> "stats:%s:%d:%d".formatted(resourceName, req.getGameId(), req.getUserId()))
                .toList());
        Map<Long, Game> gameMap = getGamesAndValidateType(gameIds, sportType, principal, blockedUserContext);
        gameMap.values().forEach(parentLock::requireCovers);

        Map<StatisticEntityId, T> existingEntities = findAllByGameAndUserIdPairs(idsToFind).stream()
                .collect(Collectors.toMap(
                        entity -> new StatisticEntityId(
                                entity.getUser().getId(), entity.getGame().getId()),
                        Function.identity()));

        Map<Long, Set<Long>> gameIdToParticipantUserIds = new HashMap<>();
        for (Long gameId : gameIds) {
            gameIdToParticipantUserIds.put(gameId, gameParticipantUserIdResolver.resolveParticipantUserIds(gameId));
        }

        Map<Long, GameOwnershipResolver.GameOwnership> gameIdToOwnership = new HashMap<>();
        for (Long gameId : gameIds) {
            gameIdToOwnership.put(gameId, gameOwnershipResolver.resolve(gameId));
        }

        Map<Long, Map<Long, Boolean>> usersInGameByGameId = new HashMap<>();
        gameIdToUserIds.forEach((gameId, userIds) ->
                usersInGameByGameId.put(gameId, gameParticipantService.areUsersInGame(userIds, gameId, principal)));
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        for (SaveRow<S> row : rows) {
            Long userId = row.request().getUserId();
            boolean inGame = usersInGameByGameId.get(row.request().getGameId()).getOrDefault(userId, false);
            if (!inGame || blocked.isBlocked(userId)) {
                throw new InvalidInputException(row.field(), "PLAYER_NOT_IN_GAME");
            }
        }

        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal);

        for (S req : saveRequests) {
            T existingEntity = existingEntities.get(new StatisticEntityId(req.getUserId(), req.getGameId()));
            PlaygroundResourceAction requiredAction =
                    existingEntity != null ? PlaygroundResourceAction.UPDATE : PlaygroundResourceAction.CREATE;

            Game game = gameMap.get(req.getGameId());
            Set<Long> participantUserIds = gameIdToParticipantUserIds.get(req.getGameId());
            var ownership = gameIdToOwnership.get(req.getGameId());
            Long targetUserId = req.getUserId();

            ResourceAttributeEnricher enricher = statisticEnricher(
                    game, ownership, participantUserIds, targetUserId, gameIdsWithResult.contains(req.getGameId()));

            canUserPerformActionStrict(
                    permissionService, permPrincipal, resourceName, existingEntity, requiredAction, enricher);
        }

        Map<Long, Set<GameWriteKind>> kindsByGameId = new HashMap<>();
        gameIds.forEach(gameId -> kindsByGameId.put(gameId, Set.of(GameWriteKind.STATS)));
        parentLock.requireWritable(kindsByGameId);

        List<T> toSave = new ArrayList<>();
        for (S req : saveRequests) {
            T existingEntity = existingEntities.get(new StatisticEntityId(req.getUserId(), req.getGameId()));
            T entity = existingEntity != null
                    ? updateStatisticEntity(existingEntity, req)
                    : createNewStatisticEntity(req, gameMap.get(req.getGameId()), userProxyMap.get(req.getUserId()));
            entity.recalculate();
            raiseVersionEvenIfNothingChanged(entity);
            toSave.add(entity);
        }
        return toSave;
    }

    private void raiseVersionEvenIfNothingChanged(T entity) {
        entity.setLastModifiedDate(Instant.now());
    }

    protected List<T> deleteStatistics(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(userIds)) {
            return List.of();
        }

        Limit batchLimit = Limit.of(100);
        Sort stableSort = Sort.by("game.id", "user.id");
        Scrollable scrollable = new Scrollable(ScrollPosition.keyset(), batchLimit, stableSort);

        List<T> deletedEntities = new ArrayList<>();
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal);

        Specification<T> baseSpec = buildBaseSpec(gameIds, userIds);

        while (true) {
            Window<T> window = getSpecificationExecutor()
                    .findBy(
                            baseSpec,
                            query -> query.sortBy(scrollable.sort())
                                    .limit(scrollable.limit().max())
                                    .scroll(scrollable.position()));

            if (window.isEmpty()) {
                break;
            }

            Map<Long, GameOwnershipResolver.GameOwnership> ownershipMap = new HashMap<>();
            Map<Long, Set<Long>> participantMap = new HashMap<>();
            for (T entity : window.getContent()) {
                Long gid = entity.getGame().getId();
                ownershipMap.computeIfAbsent(gid, gameOwnershipResolver::resolve);
                participantMap.computeIfAbsent(gid, gameParticipantUserIdResolver::resolveParticipantUserIds);
            }
            Set<Long> gameIdsWithResult = gameResultPresence.gameIdsWithResult(ownershipMap.keySet());

            assertBatchPermitted(
                    permissionService,
                    permPrincipal,
                    resourceName,
                    window.getContent(),
                    PlaygroundResourceAction.DELETE,
                    entity -> {
                        Game game = entity.getGame();
                        var ownership = ownershipMap.get(game.getId());
                        Set<Long> participantUserIds = participantMap.get(game.getId());
                        Long targetUserId =
                                entity.getUser() != null ? entity.getUser().getId() : null;
                        return statisticEnricher(
                                game,
                                ownership,
                                participantUserIds,
                                targetUserId,
                                gameIdsWithResult.contains(game.getId()));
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
            Set<Long> participantUserIds,
            Long targetUserId,
            boolean resultReported) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.statisticContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds),
                        game.getGameStatus().name(),
                        resultReported,
                        game.getStatEntryMode().name(),
                        targetUserId),
                game.getGroupId(),
                game.getLeagueId());
    }

    private Map<Long, Game> getGamesAndValidateType(
            Set<Long> gameIds,
            SportType sportType,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        Scrollable scrollable = Scrollable.unbounded();

        Map<Long, Game> gameMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, scrollable, principal, blockedUserContext);
            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
            window.forEach(game -> gameMap.put(game.getId(), game));
        } while (hasNext);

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

    protected Specification<T> gameAndUserPairSpec(Set<StatisticEntityId> pairs) {
        return (root, query, cb) -> {
            query.orderBy(
                    cb.asc(root.get("game").get("id")), cb.asc(root.get("user").get("id")));
            if (CollectionUtils.isEmpty(pairs)) {
                return cb.disjunction();
            }

            Map<Long, Set<Long>> userIdsByGameId = pairs.stream()
                    .collect(Collectors.groupingBy(
                            StatisticEntityId::gameId,
                            Collectors.mapping(StatisticEntityId::userId, Collectors.toSet())));
            return cb.or(userIdsByGameId.entrySet().stream()
                    .map(entry -> cb.and(
                            cb.equal(root.get("game").get("id"), entry.getKey()),
                            root.get("user").get("id").in(entry.getValue())))
                    .toArray(Predicate[]::new));
        };
    }

    protected abstract T createNewStatisticEntity(S req, Game game, PlaygroundUser user);

    protected abstract T updateStatisticEntity(T entity, S req);

    protected abstract List<T> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind);

    protected abstract void deleteEntities(List<Long> ids);

    protected abstract JpaSpecificationExecutor<T> getSpecificationExecutor();

    private record SaveRow<S extends AbstractStatisticSaveRequest>(S request, String field) {}
}
