package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.buildPermissionActionsOnResource;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.transaction.Transactional;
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
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class BasketballBoxScoreServiceImpl implements BasketballBoxScoreService {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final GameService gameService;
    private final ConversionService conversionService;
    private final PermissionService permissionService;

    private static final String BASKETBALL_BOX_SCORE_RESOURCE_NAME = "basketball-box-score";
    private static final int MAX_LOOPS = 5;

    @Autowired
    public BasketballBoxScoreServiceImpl(
            BasketballBoxScoreRepository basketballBoxScoreRepository,
            GameService gameService,
            ConversionService conversionService,
            PermissionService permissionService) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.gameService = gameService;
        this.conversionService = conversionService;
        this.permissionService = permissionService;
    }

    @Override
    public Window<BasketballBoxScore> getBoxScores(
            Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable, PlaygroundUser principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return Window.from(Collections.emptyList(), item -> ScrollPosition.offset());
        }

        List<BasketballBoxScore> accumulator = new ArrayList<>();
        // IdentityHashMap ensures we key by the exact object instance in memory
        Map<BasketballBoxScore, ScrollPosition> cursorMap = new IdentityHashMap<>();

        ScrollPosition currentPosition = scrollable.position();
        boolean dbHasMore = true;
        int itemsNeeded = scrollable.limit().max();
        int loops = 0;

        while (accumulator.size() < itemsNeeded && dbHasMore && loops < MAX_LOOPS) {
            // 1. Fetch a batch from DB (Fetch slightly more than needed to reduce loops)
            Window<BasketballBoxScore> rawWindow =
                    fetchFromDb(gameIds, playerIds, currentPosition, Limit.of(itemsNeeded), scrollable.sort());

            if (rawWindow.isEmpty()) {
                dbHasMore = false;
                break;
            }

            List<BasketballBoxScore> rawContent = rawWindow.getContent();

            List<PermissionActionsOnResource> actionsOnResources = rawContent.stream()
                    .map(entity -> buildPermissionActionsOnResource(
                            BASKETBALL_BOX_SCORE_RESOURCE_NAME, entity, PlaygroundResourceAction.READ))
                    .toList();

            Map<String, Boolean> canUserReadEntity = permissionService
                    .hasPermission(convertPlaygroundUserToPermissionPrincipal(principal), actionsOnResources)
                    .entrySet()
                    .stream()
                    .collect(Collectors.toMap(entry -> entry.getKey().getId(), entry -> entry.getValue()
                            .get(PlaygroundResourceAction.READ)));

            // 2. Iterate through the raw batch
            for (int i = 0; i < rawContent.size(); i++) {
                BasketballBoxScore item = rawContent.get(i);

                if (canUserReadEntity.getOrDefault(item.getId().toString(), false)) {
                    accumulator.add(item);
                    // CRITICAL: Map the item to its ORIGINAL cursor from the raw window
                    // We use 'i' (the index in the raw batch) to get the correct DB position
                    cursorMap.put(item, rawWindow.positionAt(i));
                }

                // Stop if we filled the requested page size
                if (accumulator.size() >= itemsNeeded) {
                    break;
                }
            }

            // 3. Prepare for the next loop iteration (if needed)
            // We move the cursor to the END of the current raw window, so the next fetch
            // starts after the items we just evaluated (whether we kept them or not).
            if (!rawWindow.isEmpty()) {
                currentPosition = rawWindow.positionAt(rawWindow.size() - 1);
            }

            dbHasMore = rawWindow.hasNext();
            loops++;
        }

        // 4. Determine final hasNext
        // True if the DB has more rows OR if we hit our loop limit before filling the page
        boolean finalHasNext = dbHasMore || (loops >= MAX_LOOPS && accumulator.size() < itemsNeeded);

        return Window.from(accumulator, index -> cursorMap.get(accumulator.get(index)), finalHasNext);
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

    @Override
    @Transactional
    public BasketballBoxScore saveBoxScore(BasketballBoxScoreSaveRequest saveRequest, PlaygroundUser principal) {
        Game game = getGameAndValidateType(saveRequest.getGameId());
        BasketballBoxScore detachedBoxScoreStatistics = createDetachedBasketballBoxScore(saveRequest, game);
        return basketballBoxScoreRepository.save(detachedBoxScoreStatistics);
    }

    @Override
    public List<BasketballBoxScore> saveBoxScores(
            Set<BasketballBoxScoreSaveRequest> saveRequest, PlaygroundUser principal) {
        Map<Long, Game> gameIdToGame = getGamesAndValidateType(saveRequest.stream()
                .map(BasketballBoxScoreSaveRequest::getGameId)
                .collect(Collectors.toSet()));
        Set<BasketballBoxScore> detachedBoxScoreStatistics = saveRequest.stream()
                .map(boxScoreSaveRequest -> createDetachedBasketballBoxScore(
                        boxScoreSaveRequest, gameIdToGame.get(boxScoreSaveRequest.getGameId())))
                .collect(Collectors.toSet());
        return basketballBoxScoreRepository.saveAll(detachedBoxScoreStatistics);
    }

    @Override
    @Transactional
    public void deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds, PlaygroundUser principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return;
        }

        // 1. Define a reasonable batch size (e.g., 100 to 500)
        Limit batchLimit = Limit.of(100);

        // 2. Define a stable sort (Critical for consistent batching)
        Sort stableSort = Sort.by("game.id", "player.id");

        while (true) {
            // 3. ALWAYS fetch from the "Start" (Keyset usually defaults to start if fresh)
            // Since we are deleting the previous batch, the "next" items move to the front.
            Window<BasketballBoxScore> window = fetchFromDb(
                    gameIds,
                    playerIds,
                    ScrollPosition.keyset(), // Start fresh every time
                    batchLimit,
                    stableSort);

            // 4. Break condition: No more items to delete
            if (window.isEmpty()) {
                break;
            }

            // 5. Prepare Permission Checks
            List<PermissionActionsOnResource> actionsOnResources = window.stream()
                    .map(entity -> buildPermissionActionsOnResource(
                            BASKETBALL_BOX_SCORE_RESOURCE_NAME, entity, PlaygroundResourceAction.DELETE))
                    .toList();

            Map<String, Boolean> canUserDeleteEntity = permissionService
                    .hasPermission(convertPlaygroundUserToPermissionPrincipal(principal), actionsOnResources)
                    .entrySet()
                    .stream()
                    .collect(Collectors.toMap(
                            // Assuming key is the resource ID string passed in step 5
                            entry -> entry.getKey().getId(),
                            entry -> entry.getValue().get(PlaygroundResourceAction.DELETE)));

            List<StatisticEntityId> idsToDelete = new ArrayList<>();

            // 6. Verify Permissions
            for (BasketballBoxScore boxScore : window) {
                String resourceKey = boxScore.getId().toString();

                if (!canUserDeleteEntity.getOrDefault(resourceKey, false)) {
                    // Fail fast: If one is denied, the whole transaction rolls back
                    throw new AccessDeniedException(String.format(
                            "User cannot delete box score [Player: %d, Game: %d]",
                            boxScore.getId().getPlayerId(), boxScore.getId().getGameId()));
                }
                idsToDelete.add(boxScore.getId());
            }

            // 7. Perform Batch Delete
            basketballBoxScoreRepository.deleteAllByIdInBatch(idsToDelete);
            basketballBoxScoreRepository.flush();
        }
    }

    // Validates that the gameId is a basketball game
    private Game getGameAndValidateType(Long gameId) {
        Game game = gameService.getGameStrict(gameId);
        if (SportType.BASKETBALL != game.getSportType()) {
            throw new RuntimeException("Must be a basketball game to save a basketball box score");
        }
        return game;
    }

    private Map<Long, Game> getGamesAndValidateType(Set<Long> gameIds) {
        List<Game> games = gameService.getGames(gameIds);
        games.forEach(game -> {
            if (SportType.BASKETBALL != game.getSportType()) {
                throw new RuntimeException("Must be a basketball game to save a basketball box score");
            }
        });

        return games.stream().collect(Collectors.toMap(Game::getId, Function.identity()));
    }

    private BasketballBoxScore createDetachedBasketballBoxScore(BasketballBoxScoreSaveRequest saveRequest, Game game) {
        Player player = new Player(saveRequest.getPlayerId());
        BasketballBoxScore detachedBoxScoreStatistics =
                conversionService.convert(saveRequest, BasketballBoxScore.class);
        detachedBoxScoreStatistics.setPlayer(player);
        detachedBoxScoreStatistics.setGame(game);
        detachedBoxScoreStatistics.setId(new StatisticEntityId(player.getId(), game.getId()));
        return detachedBoxScoreStatistics;
    }
}
