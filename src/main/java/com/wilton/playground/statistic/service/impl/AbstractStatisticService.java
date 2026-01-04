package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.buildPermissionActionsOnResource;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.AbstractConnectionService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.service.dto.AbstractStatisticSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.ArrayList;
import java.util.Collections;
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
import org.springframework.security.access.AccessDeniedException;

public abstract class AbstractStatisticService<T extends AbstractStatistic, S extends AbstractStatisticSaveRequest>
        extends AbstractConnectionService<T, AbstractStatisticService.StatisticFetchQuery> {
    protected final SportType sportType;
    protected final GameService gameService;
    protected final PlayerRepository playerRepository;

    protected AbstractStatisticService(
            String resourceName,
            SportType sportType,
            GameService gameService,
            PlayerRepository playerRepository,
            PermissionService permissionService) {
        super(resourceName, permissionService);
        this.sportType = sportType;
        this.gameService = gameService;
        this.playerRepository = playerRepository;
    }

    protected Window<T> getStatistics(StatisticFetchQuery fetchQuery, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(fetchQuery.getGameIds()) && CollectionUtils.isEmpty(fetchQuery.getPlayerIds())) {
            return Window.from(Collections.emptyList(), item -> ScrollPosition.offset());
        }

        return super.getEntityWithPermissionCheck(fetchQuery, principal);
    }

    protected List<T> convertSaveRequestsToEntities(Set<S> saveRequests, PlaygroundPrincipal principal) {
        // 1. Pre-fetch Data
        Set<Long> gameIds = saveRequests.stream()
                .map(AbstractStatisticSaveRequest::getGameId)
                .collect(Collectors.toSet());
        Map<Long, Game> gameMap = getGamesAndValidateType(gameIds, sportType);

        Map<Long, Player> playerProxyMap = saveRequests.stream()
                .map(AbstractStatisticSaveRequest::getPlayerId)
                .distinct()
                .collect(Collectors.toMap(Function.identity(), playerRepository::getReferenceById));

        Set<StatisticEntityId> idsToFind = saveRequests.stream()
                .map(r -> new StatisticEntityId(r.getPlayerId(), r.getGameId()))
                .collect(Collectors.toSet());

        Map<StatisticEntityId, T> existingEntities =
                findAllById(idsToFind).stream().collect(Collectors.toMap(T::getId, Function.identity()));

        // 2. Build Permission Requests
        List<PermissionActionsOnResource> permissionChecks = new ArrayList<>();

        // We use this map to link the Permission Result back to the Save Request
        // Key: Resource ID (String), Value: The SaveRequest object
        Map<String, S> resourceIdToRequestMap = new java.util.HashMap<>();

        for (S req : saveRequests) {
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            T existing = existingEntities.get(id);

            PermissionActionsOnResource action;
            if (existing != null) {
                // UPDATE case: Check against the specific existing entity
                action = buildPermissionActionsOnResource(resourceName, existing, PlaygroundResourceAction.UPDATE);
            } else {
                // CREATE case: Check against the Game (Parent) or Null (Global) depending on your policy
                // Using 'null' entity typically implies checking "Create" on the Resource Type generally
                action = buildPermissionActionsOnResource(resourceName, null, PlaygroundResourceAction.CREATE);
            }
            permissionChecks.add(action);
            resourceIdToRequestMap.put(action.getResource().getId(), req);
        }

        // 3. Execute Batch Check
        Map<String, Map<PlaygroundResourceAction, Boolean>> permissions = permissionService
                .hasPermission(convertPlaygroundUserToPermissionPrincipal(principal), permissionChecks)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(e -> e.getKey().getId(), Map.Entry::getValue));

        // 4. Validate & Prepare Saves
        List<T> toSave = new ArrayList<>();

        for (Map.Entry<String, S> entry : resourceIdToRequestMap.entrySet()) {
            String resourceKey = entry.getKey();
            S req = entry.getValue();
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            T existingEntity = existingEntities.get(id);
            boolean isUpdate = existingEntity == null;

            Map<PlaygroundResourceAction, Boolean> perms = permissions.get(resourceKey);
            PlaygroundResourceAction requiredAction =
                    isUpdate ? PlaygroundResourceAction.UPDATE : PlaygroundResourceAction.CREATE;

            if (perms == null || !perms.getOrDefault(requiredAction, false)) {
                throw new AccessDeniedException(String.format(
                        "User cannot %s box score [Player: %d, Game: %d]",
                        requiredAction, req.getPlayerId(), req.getGameId()));
            }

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
        StatisticFetchQuery fetchQuery = new StatisticFetchQuery(
                gameIds, playerIds, new Scrollable(ScrollPosition.keyset(), batchLimit, stableSort));

        PermissionPrincipal permissionPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);

        List<T> deletedEntities = new ArrayList<>();

        while (true) {
            // We use .keyset() (start) repeatedly because we are deleting the items we just found.
            Window<T> window = fetchFromDb(fetchQuery);

            if (window.isEmpty()) {
                break;
            }

            Map<String, Boolean> canDeleteMap =
                    checkBatchPermissions(window.getContent(), permissionPrincipal, PlaygroundResourceAction.DELETE);

            List<StatisticEntityId> idsToDelete = new ArrayList<>();
            for (T item : window) {
                if (!canDeleteMap.getOrDefault(item.getId().toString(), false)) {
                    throw new AccessDeniedException(String.format(
                            "User cannot delete box score [Player: %d, Game: %d]",
                            item.getId().getPlayerId(), item.getId().getGameId()));
                }
                idsToDelete.add(item.getId());
                deletedEntities.add(item);
            }

            deleteEntities(idsToDelete);
        }

        return deletedEntities;
    }

    private Map<Long, Game> getGamesAndValidateType(Set<Long> gameIds, SportType sportType) {
        List<Game> games = gameService.getGames(gameIds);
        Map<Long, Game> gameMap = games.stream().collect(Collectors.toMap(Game::getId, Function.identity()));

        // Validate all requested IDs exist and are valid types
        for (Long id : gameIds) {
            Game game = gameMap.get(id);
            if (game == null) {
                throw new ResourceNotFoundException("game", "id", id);
            }
            if (sportType != game.getSportType()) {
                throw new IllegalArgumentException("Game " + id + " is not a " + sportType + " game");
            }
        }
        return gameMap;
    }

    protected abstract T createNewStatisticEntity(S req, Game game, Player player);

    protected abstract T updateStatisticEntity(T entity, S req);
    // Abstract Methods
    protected abstract List<T> findAllById(Set<StatisticEntityId> idsToFind);

    protected abstract T convertSaveRequestToEntity(S req);

    protected abstract void deleteEntities(List<StatisticEntityId> ids);

    protected static class StatisticFetchQuery extends AbstractConnectionService.FetchQuery {
        private final Set<Long> gameIds;
        private final Set<Long> playerIds;

        protected StatisticFetchQuery(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
            super(scrollable);
            this.gameIds = gameIds;
            this.playerIds = playerIds;
        }

        public Set<Long> getGameIds() {
            return gameIds;
        }

        public Set<Long> getPlayerIds() {
            return playerIds;
        }
    }
}
