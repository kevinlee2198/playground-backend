package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.GameResultReads;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.dto.ShownGameChange;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameChangeController {

    private static final Sort NEWEST_FIRST = Sort.by("changedAt", "id").descending();

    private final GameResultReads gameResultReads;
    private final GameSideService gameSideService;
    private final AthletesAsShown athletesAsShown;

    @Autowired
    GameChangeController(
            GameResultReads gameResultReads, GameSideService gameSideService, AthletesAsShown athletesAsShown) {
        this.gameResultReads = gameResultReads;
        this.gameSideService = gameSideService;
        this.athletesAsShown = athletesAsShown;
    }

    @SchemaMapping(typeName = "Game", field = "changes")
    public Window<ShownGameChange> changes(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                NEWEST_FIRST);
        return gameResultReads.changes(game.getId(), scrollable, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameChange", field = "by")
    public Map<ShownGameChange, PersonGraphQLDto> by(
            List<ShownGameChange> changes,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        List<ShownGameChange> bySomebody =
                changes.stream().filter(change -> change.byUserId() != null).toList();
        return athletesAsShown.personsWithAccounts(
                bySomebody, ShownGameChange::byUserId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameChange", field = "winnerSide")
    public Map<ShownGameChange, GameSideGraphQLDto> winnerSide(List<ShownGameChange> changes) {
        Set<Long> sideIds = changes.stream()
                .map(ShownGameChange::winnerSideId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, GameSide> sides = sideIds.isEmpty()
                ? Map.of()
                : gameSideService.getSidesByIds(sideIds).stream()
                        .collect(Collectors.toMap(GameSide::getId, Function.identity()));
        Map<ShownGameChange, GameSideGraphQLDto> winners = new HashMap<>();
        for (ShownGameChange change : changes) {
            if (change.winnerSideId() != null && sides.containsKey(change.winnerSideId())) {
                winners.put(change, GameSideGraphQLDto.of(sides.get(change.winnerSideId())));
            }
        }
        return winners;
    }
}
