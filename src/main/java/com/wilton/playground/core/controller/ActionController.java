package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import graphql.schema.DataFetchingEnvironment;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class ActionController {

    // graphql-java dispatches a level's loader once for each question of that level. With one loader for both,
    // the later dispatches of the game's level take the teams' questions as they come in, in one batch or more.
    private static final String GAME_ACTIONS_LOADER = "gameActions";
    private static final String TEAM_ACTIONS_LOADER = "teamActions";

    @Autowired
    ActionController(GameActions gameActions, BatchLoaderRegistry batchLoaderRegistry) {
        for (String loader : List.of(GAME_ACTIONS_LOADER, TEAM_ACTIONS_LOADER)) {
            batchLoaderRegistry
                    .<GameQuestion, Boolean>forName(loader)
                    .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                            () -> gameActions.can(questions, SecurityUtil.principalIn(environment.getContext()))));
        }
    }

    @SchemaMapping(typeName = "Game", field = "can")
    public CompletableFuture<Boolean> gameCan(
            GameGraphQLDto game,
            @Argument Action action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        return answer(GAME_ACTIONS_LOADER, GameQuestion.ofGame(game.getId(), action), principal, environment);
    }

    @SchemaMapping(typeName = "TeamInstance", field = "can")
    public CompletableFuture<Boolean> teamCan(
            TeamInstanceGraphQLDto team,
            @Argument Action action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        return answer(
                TEAM_ACTIONS_LOADER,
                GameQuestion.ofTeam(team.getGameId(), team.getId(), action),
                principal,
                environment);
    }

    @SchemaMapping(typeName = "GameSide", field = "can")
    public CompletableFuture<Boolean> sideCan(
            GameSideGraphQLDto side,
            @Argument Action action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        return answer(
                TEAM_ACTIONS_LOADER, GameQuestion.ofTeam(side.gameId(), side.id(), action), principal, environment);
    }

    private static CompletableFuture<Boolean> answer(
            String loaderName,
            GameQuestion question,
            PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        if (principal == null) {
            return CompletableFuture.completedFuture(false);
        }
        DataLoader<GameQuestion, Boolean> loader = environment.getDataLoader(loaderName);
        return loader.load(question);
    }
}
