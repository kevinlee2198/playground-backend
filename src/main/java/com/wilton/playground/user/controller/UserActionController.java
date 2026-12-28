package com.wilton.playground.user.controller;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.UserActions;
import com.wilton.playground.user.service.UserQuestion;
import graphql.GraphQLContext;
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
class UserActionController {

    private static final String USER_ACTIONS_LOADER = "userActions";
    private static final String PRINCIPAL_CONTEXT_KEY = "principal";

    @Autowired
    UserActionController(UserActions userActions, BatchLoaderRegistry batchLoaderRegistry) {
        batchLoaderRegistry
                .<UserQuestion, Boolean>forName(USER_ACTIONS_LOADER)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(() -> userActions.can(
                        questions, environment.<GraphQLContext>getContext().get(PRINCIPAL_CONTEXT_KEY))));
    }

    @SchemaMapping(typeName = "User", field = "can")
    public CompletableFuture<Boolean> can(
            UserGraphQLDto user, @Argument Action action, DataFetchingEnvironment environment) {
        DataLoader<UserQuestion, Boolean> loader = environment.getDataLoader(USER_ACTIONS_LOADER);
        return loader.load(new UserQuestion(user.getId(), action));
    }
}
