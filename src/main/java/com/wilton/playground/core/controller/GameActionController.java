package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAthleteAction;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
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
class GameActionController {

    // graphql-java dispatches a level's loader once for each question of that level. With one loader for all,
    // the later dispatches of the game's level take the sides' questions as they come in, in one batch or more.
    private static final String GAME_ACTIONS_LOADER = "gameActions";
    private static final String SIDE_ACTIONS_LOADER = "sideActions";
    private static final String ATHLETE_ACTIONS_LOADER = "athleteActions";

    @Autowired
    GameActionController(GameActions gameActions, BatchLoaderRegistry batchLoaderRegistry) {
        for (String loader : List.of(GAME_ACTIONS_LOADER, SIDE_ACTIONS_LOADER, ATHLETE_ACTIONS_LOADER)) {
            batchLoaderRegistry
                    .<GameQuestion, Boolean>forName(loader)
                    .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                            () -> gameActions.can(questions, SecurityUtil.principalIn(environment.getContext()))));
        }
    }

    @SchemaMapping(typeName = "Game", field = "can")
    public CompletableFuture<Boolean> gameCan(
            GameGraphQLDto game,
            @Argument GameAction action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        if (principal == null && action != GameAction.ANSWER) {
            return CompletableFuture.completedFuture(false);
        }
        return answer(GAME_ACTIONS_LOADER, GameQuestion.ofGame(game.getId(), action), environment);
    }

    @SchemaMapping(typeName = "GameSide", field = "can")
    public CompletableFuture<Boolean> sideCan(
            GameSideGraphQLDto side,
            @Argument GameSideAction action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        if (principal == null) {
            return CompletableFuture.completedFuture(false);
        }
        return answer(SIDE_ACTIONS_LOADER, GameQuestion.ofSide(side.gameId(), side.id(), action), environment);
    }

    @SchemaMapping(typeName = "GameAthlete", field = "can")
    public CompletableFuture<Boolean> athleteCan(
            GameAthleteGraphQLDto athlete,
            @Argument GameAthleteAction action,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            DataFetchingEnvironment environment) {
        if (principal == null) {
            return CompletableFuture.completedFuture(false);
        }
        Long gameId = athlete.givenAnswer().gameId();
        return answer(ATHLETE_ACTIONS_LOADER, GameQuestion.ofAthlete(gameId, athlete.id(), action), environment);
    }

    private static CompletableFuture<Boolean> answer(
            String loaderName, GameQuestion question, DataFetchingEnvironment environment) {
        DataLoader<GameQuestion, Boolean> loader = environment.getDataLoader(loaderName);
        return loader.load(question);
    }
}
