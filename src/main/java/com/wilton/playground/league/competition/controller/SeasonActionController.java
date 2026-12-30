package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.service.SeasonAction;
import com.wilton.playground.league.competition.service.SeasonQuestion;
import com.wilton.playground.league.competition.service.SeasonService;
import graphql.schema.DataFetchingEnvironment;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class SeasonActionController {

    private static final String SEASON_ACTIONS_LOADER = "seasonActions";

    @Autowired
    SeasonActionController(SeasonService seasonService, BatchLoaderRegistry batchLoaderRegistry) {
        batchLoaderRegistry
                .<SeasonQuestion, Boolean>forName(SEASON_ACTIONS_LOADER)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                        () -> seasonService.can(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @SchemaMapping(typeName = "Season", field = "can")
    public CompletableFuture<Boolean> can(
            SeasonGraphQLDto season, @Argument SeasonAction action, DataFetchingEnvironment environment) {
        DataLoader<SeasonQuestion, Boolean> loader = environment.getDataLoader(SEASON_ACTIONS_LOADER);
        return loader.load(new SeasonQuestion(season.getId(), action));
    }
}
