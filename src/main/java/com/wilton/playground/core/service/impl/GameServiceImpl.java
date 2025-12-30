package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.buildPermissionActionsOnResource;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;
import static com.wilton.playground.common.security.SecurityUtil.filterEntities;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameServiceImpl implements GameService {
    public static final String GAME_RESOURCE_NAME = "game";
    private static final int MAX_LOOPS = 5;

    private final GameRepository gameRepository;
    private final PermissionService permissionService;

    @Autowired
    public GameServiceImpl(GameRepository gameRepository, PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<Game> getGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, value, PlaygroundResourceAction.READ));
        return game;
    }

    @Override
    public Optional<Game> getGame(Long id) {
        return gameRepository.findById(id);
    }

    @Override
    public Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getGame(id, principal).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    public Game getGameStrict(Long id) throws ResourceNotFoundException {
        return getGame(id).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    public List<Game> getGames(Set<Long> ids) {
        return gameRepository.findAllById(ids);
    }

    @Override
    public List<Game> getGames(Set<Long> ids, PlaygroundPrincipal principal) {
        List<Game> games = getGames(ids);

        return filterEntities(permissionService, principal, GAME_RESOURCE_NAME, games, PlaygroundResourceAction.READ);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getGames(QueryGameRequest request, Scrollable scrollable, PlaygroundPrincipal principal) {
        Specification<Game> spec = GameSpecificationBuilder.withFilter(request);

        List<Game> accumulator = new ArrayList<>();
        // IdentityHashMap is good here to avoid potential equals/hashCode overhead
        Map<Game, ScrollPosition> cursorMap = new IdentityHashMap<>();

        ScrollPosition currentPosition = scrollable.position();
        boolean dbHasMore = true;
        int itemsNeeded = scrollable.limit().max();
        int loops = 0;

        while (accumulator.size() < itemsNeeded && dbHasMore && loops < MAX_LOOPS) {

            // FIX 1: Create effectively final variable for lambda
            ScrollPosition batchPosition = currentPosition;

            // 1. Fetch Batch
            Window<Game> rawWindow = gameRepository.findBy(
                    spec,
                    query -> query.sortBy(scrollable.sort()).limit(itemsNeeded).scroll(batchPosition));

            if (rawWindow.isEmpty()) {
                dbHasMore = false;
                break;
            }

            // 2. Batch Permission Check
            Map<String, Boolean> permissions =
                    checkBatchPermissions(rawWindow.getContent(), principal, PlaygroundResourceAction.READ);

            // 3. Filter & Accumulate
            List<Game> rawContent = rawWindow.getContent();
            for (int i = 0; i < rawContent.size(); i++) {
                Game item = rawContent.get(i);

                // Only add if user has permission
                if (permissions.getOrDefault(item.getId().toString(), false)) {
                    accumulator.add(item);
                    // CRITICAL: Map the item to its ORIGINAL cursor from the DB
                    // This ensures that if the user starts the next page from this item,
                    // the DB knows exactly where to resume.
                    cursorMap.put(item, rawWindow.positionAt(i));
                }

                // Stop processing this batch if we have enough items
                if (accumulator.size() >= itemsNeeded) break;
            }

            // 4. Advance Cursor for the next loop iteration
            if (!rawWindow.isEmpty()) {
                // Move the cursor to the very last item we fetched from DB (even if we filtered it out)
                currentPosition = rawWindow.positionAt(rawWindow.size() - 1);
            }

            dbHasMore = rawWindow.hasNext();
            loops++;
        }

        // FIX 2: Simplified boolean logic
        // If DB has more, we have more. If DB is empty, we are done.
        return Window.from(accumulator, index -> cursorMap.get(accumulator.get(index)), dbHasMore);
    }

    @Override
    @Transactional
    public Game createGame(CreateGameRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Game gameToSave = new Game();
        gameToSave.setStartDate(request.getStartDate());
        gameToSave.setSportType(request.getSportType());
        return gameRepository.save(gameToSave);
    }

    @Override
    @Transactional
    public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
        Game game = getGameStrict(request.getId());
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, game, PlaygroundResourceAction.UPDATE);

        request.getStartDate().ifPresent(startDate -> {
            if (game.getEndDate() != null && startDate.isAfter(game.getEndDate())) {
                throw new IllegalStateException("start date cannot be after end date");
            }
            game.setStartDate(startDate);
        });

        callIfNotOmitted(request.getEndDate(), endDate -> {
            if (game.getStartDate() != null && endDate != null && endDate.isBefore(game.getStartDate())) {
                throw new IllegalStateException("end date cannot be after end date");
            }
            game.setEndDate(endDate);
        });
        return gameRepository.save(game);
    }

    @Override
    @Transactional
    public Optional<Game> deleteGame(Long id, PlaygroundPrincipal principal) {
        Optional<Game> game = getGame(id);
        game.ifPresent(foundGame -> {
            canUserPerformActionStrict(
                    permissionService, principal, GAME_RESOURCE_NAME, foundGame, PlaygroundResourceAction.DELETE);
            gameRepository.deleteById(id);
        });
        return game;
    }

    private Map<String, Boolean> checkBatchPermissions(
            List<Game> entities, PlaygroundPrincipal user, PlaygroundResourceAction action) {

        List<PermissionActionsOnResource> checks = entities.stream()
                .map(e -> buildPermissionActionsOnResource(GAME_RESOURCE_NAME, e, action))
                .toList();

        return permissionService
                .hasPermission(convertPlaygroundUserToPermissionPrincipal(user), checks)
                .entrySet()
                .stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().getId(), e -> e.getValue().get(action)));
    }
}
