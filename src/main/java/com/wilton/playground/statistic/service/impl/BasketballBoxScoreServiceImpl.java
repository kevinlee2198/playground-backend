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
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.listener.dto.BasketballScoreChangeEvent;
import com.wilton.playground.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class BasketballBoxScoreServiceImpl implements BasketballBoxScoreService {

    private static final String BASKETBALL_BOX_SCORE_RESOURCE_NAME = "basketball-box-score";
    private static final int MAX_LOOPS = 5;

    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final GameService gameService;
    private final PlayerRepository playerRepository;
    private final ApplicationEventPublisher publisher; // todo - switch the an external queue
    private final ConversionService conversionService;
    private final PermissionService permissionService;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BasketballBoxScoreServiceImpl(
            BasketballBoxScoreRepository basketballBoxScoreRepository,
            GameService gameService,
            PlayerRepository playerRepository,
            ApplicationEventPublisher publisher,
            ConversionService conversionService,
            PermissionService permissionService) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.gameService = gameService;
        this.playerRepository = playerRepository;
        this.publisher = publisher;
        this.conversionService = conversionService;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional(readOnly = true) // 1. ADDED: Transactional for reads
    public Window<BasketballBoxScore> getBoxScores(
            Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return Window.from(Collections.emptyList(), item -> ScrollPosition.offset());
        }

        List<BasketballBoxScore> accumulator = new ArrayList<>();
        Map<BasketballBoxScore, ScrollPosition> cursorMap = new IdentityHashMap<>();

        ScrollPosition currentPosition = scrollable.position();
        boolean dbHasMore = true;
        int itemsNeeded = scrollable.limit().max();
        int loops = 0;

        while (accumulator.size() < itemsNeeded && dbHasMore && loops < MAX_LOOPS) {

            // 1. Fetch Batch
            Window<BasketballBoxScore> rawWindow =
                    fetchFromDb(gameIds, playerIds, currentPosition, Limit.of(itemsNeeded), scrollable.sort());

            if (rawWindow.isEmpty()) {
                dbHasMore = false;
                break;
            }

            // 2. Batch Permission Check
            Map<String, Boolean> permissions =
                    checkBatchPermissions(rawWindow.getContent(), principal, PlaygroundResourceAction.READ);

            // 3. Filter & Accumulate
            List<BasketballBoxScore> rawContent = rawWindow.getContent();
            for (int i = 0; i < rawContent.size(); i++) {
                BasketballBoxScore item = rawContent.get(i);
                if (permissions.getOrDefault(item.getId().toString(), false)) {
                    accumulator.add(item);
                    cursorMap.put(item, rawWindow.positionAt(i));
                }
                if (accumulator.size() >= itemsNeeded) break;
            }

            // 4. Advance Cursor
            if (!rawWindow.isEmpty()) {
                currentPosition = rawWindow.positionAt(rawWindow.size() - 1);
            }
            dbHasMore = rawWindow.hasNext();
            loops++;
        }

        // 2. CLEANUP: Simplified boolean logic
        return Window.from(accumulator, index -> cursorMap.get(accumulator.get(index)), dbHasMore);
    }

    @Override
    @Transactional
    public List<BasketballBoxScore> saveBoxScores(
            Set<BasketballBoxScoreSaveRequest> saveRequests, PlaygroundPrincipal principal) {

        // 1. Pre-fetch Data
        Set<Long> gameIds = saveRequests.stream()
                .map(BasketballBoxScoreSaveRequest::getGameId)
                .collect(Collectors.toSet());
        Map<Long, Game> gameMap = getGamesAndValidateType(gameIds);

        Map<Long, Player> playerProxyMap = saveRequests.stream()
                .map(BasketballBoxScoreSaveRequest::getPlayerId)
                .distinct()
                .collect(Collectors.toMap(Function.identity(), playerRepository::getReferenceById));

        Set<StatisticEntityId> idsToFind = saveRequests.stream()
                .map(r -> new StatisticEntityId(r.getPlayerId(), r.getGameId()))
                .collect(Collectors.toSet());

        Map<StatisticEntityId, BasketballBoxScore> existingEntities =
                basketballBoxScoreRepository.findAllById(idsToFind).stream()
                        .collect(Collectors.toMap(BasketballBoxScore::getId, Function.identity()));

        // 2. Build Permission Requests
        List<PermissionActionsOnResource> permissionChecks = new ArrayList<>();

        // We use this map to link the Permission Result back to the Save Request
        // Key: Resource ID (String), Value: The SaveRequest object
        Map<String, BasketballBoxScoreSaveRequest> resourceIdToRequestMap = new java.util.HashMap<>();

        for (BasketballBoxScoreSaveRequest req : saveRequests) {
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            BasketballBoxScore existing = existingEntities.get(id);

            PermissionActionsOnResource action;
            if (existing != null) {
                // UPDATE case: Check against the specific existing entity
                action = buildPermissionActionsOnResource(
                        BASKETBALL_BOX_SCORE_RESOURCE_NAME, existing, PlaygroundResourceAction.UPDATE);
            } else {
                // CREATE case: Check against the Game (Parent) or Null (Global) depending on your policy
                // Using 'null' entity typically implies checking "Create" on the Resource Type generally
                action = buildPermissionActionsOnResource(
                        BASKETBALL_BOX_SCORE_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);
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
        List<BasketballBoxScore> toSave = new ArrayList<>();

        for (Map.Entry<String, BasketballBoxScoreSaveRequest> entry : resourceIdToRequestMap.entrySet()) {
            String resourceKey = entry.getKey();
            BasketballBoxScoreSaveRequest req = entry.getValue();
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            boolean isUpdate = existingEntities.containsKey(id);

            Map<PlaygroundResourceAction, Boolean> perms = permissions.get(resourceKey);
            PlaygroundResourceAction requiredAction =
                    isUpdate ? PlaygroundResourceAction.UPDATE : PlaygroundResourceAction.CREATE;

            if (perms == null || !perms.getOrDefault(requiredAction, false)) {
                throw new AccessDeniedException(String.format(
                        "User cannot %s box score [Player: %d, Game: %d]",
                        requiredAction, req.getPlayerId(), req.getGameId()));
            }

            BasketballBoxScore entity = createDetachedBasketballBoxScore(
                    req, gameMap.get(req.getGameId()), playerProxyMap.get(req.getPlayerId()));
            toSave.add(entity);
        }

        List<BasketballBoxScore> boxScores = basketballBoxScoreRepository.saveAll(toSave);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                boxScores.forEach(boxScore -> publisher.publishEvent(
                        new BasketballScoreChangeEvent(boxScore.getId().getGameId())));
            }
        });

        return boxScores;
    }

    @Override
    @Transactional
    public void deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) return;

        Limit batchLimit = Limit.of(100);
        Sort stableSort = Sort.by("game.id", "player.id");

        PermissionPrincipal permissionPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);

        while (true) {
            // We use .keyset() (start) repeatedly because we are deleting the items we just found.
            Window<BasketballBoxScore> window =
                    fetchFromDb(gameIds, playerIds, ScrollPosition.keyset(), batchLimit, stableSort);

            if (window.isEmpty()) {
                break;
            }

            Map<String, Boolean> canDeleteMap =
                    checkBatchPermissions(window.getContent(), permissionPrincipal, PlaygroundResourceAction.DELETE);

            List<StatisticEntityId> idsToDelete = new ArrayList<>();
            for (BasketballBoxScore item : window) {
                if (!canDeleteMap.getOrDefault(item.getId().toString(), false)) {
                    throw new AccessDeniedException(String.format(
                            "User cannot delete box score [Player: %d, Game: %d]",
                            item.getId().getPlayerId(), item.getId().getGameId()));
                }
                idsToDelete.add(item.getId());
            }

            basketballBoxScoreRepository.deleteAllByIdInBatch(idsToDelete);

            basketballBoxScoreRepository.flush();
            entityManager.clear();
        }
    }

    // --- Helpers ---

    // 5. REFACTOR: Overloaded helper to accept the PermissionPrincipal directly
    private Map<String, Boolean> checkBatchPermissions(
            List<BasketballBoxScore> entities,
            PermissionPrincipal permissionPrincipal,
            PlaygroundResourceAction action) {

        List<PermissionActionsOnResource> checks = entities.stream()
                .map(e -> buildPermissionActionsOnResource(BASKETBALL_BOX_SCORE_RESOURCE_NAME, e, action))
                .toList();

        return permissionService.hasPermission(permissionPrincipal, checks).entrySet().stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().getId(), e -> e.getValue().get(action)));
    }

    // Bridge method for the other callers still passing the raw User entity
    private Map<String, Boolean> checkBatchPermissions(
            List<BasketballBoxScore> entities, PlaygroundPrincipal user, PlaygroundResourceAction action) {
        return checkBatchPermissions(entities, convertPlaygroundUserToPermissionPrincipal(user), action);
    }

    private Window<BasketballBoxScore> fetchFromDb(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, position, limit, sort);
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return basketballBoxScoreRepository.findAllByPlayer_IdIn(playerIds, position, limit, sort);
        } else {
            return basketballBoxScoreRepository.findAllByGame_IdIn(gameIds, position, limit, sort);
        }
    }

    private Map<Long, Game> getGamesAndValidateType(Set<Long> gameIds) {
        List<Game> games = gameService.getGames(gameIds);
        Map<Long, Game> gameMap = games.stream().collect(Collectors.toMap(Game::getId, Function.identity()));

        // Validate all requested IDs exist and are valid types
        for (Long id : gameIds) {
            Game game = gameMap.get(id);
            if (game == null) {
                throw new ResourceNotFoundException("game", "id", id);
            }
            if (SportType.BASKETBALL != game.getSportType()) {
                throw new IllegalArgumentException("Game " + id + " is not a basketball game");
            }
        }
        return gameMap;
    }

    private BasketballBoxScore createDetachedBasketballBoxScore(
            BasketballBoxScoreSaveRequest saveRequest, Game game, Player player) {
        // DTO Conversion assumes fields match. Ensure DTO has basic stats.
        BasketballBoxScore entity = conversionService.convert(saveRequest, BasketballBoxScore.class);
        entity.setPlayer(player);
        entity.setGame(game);
        entity.setId(new StatisticEntityId(player.getId(), game.getId()));
        return entity;
    }
}
