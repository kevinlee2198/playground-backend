package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.CommunityQuestion.Kind;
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
class CommunityActionController {

    @Autowired
    CommunityActionController(CommunityActions communityActions, BatchLoaderRegistry batchLoaderRegistry) {
        for (Kind kind : Kind.values()) {
            batchLoaderRegistry
                    .<CommunityQuestion, Boolean>forName(loaderOf(kind))
                    .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                            () -> communityActions.can(questions, SecurityUtil.principalIn(environment.getContext()))));
        }
    }

    @SchemaMapping(typeName = "League", field = "can")
    public CompletableFuture<Boolean> leagueCan(
            LeagueGraphQLDto league, @Argument Action action, DataFetchingEnvironment environment) {
        return answer(new CommunityQuestion(Kind.LEAGUE, league.getId(), action), environment);
    }

    @SchemaMapping(typeName = "Group", field = "can")
    public CompletableFuture<Boolean> groupCan(
            GroupGraphQLDto group, @Argument Action action, DataFetchingEnvironment environment) {
        return answer(new CommunityQuestion(Kind.GROUP, group.getId(), action), environment);
    }

    @SchemaMapping(typeName = "Organization", field = "can")
    public CompletableFuture<Boolean> organizationCan(
            OrganizationGraphQLDto organization, @Argument Action action, DataFetchingEnvironment environment) {
        return answer(new CommunityQuestion(Kind.ORGANIZATION, organization.getId(), action), environment);
    }

    private static CompletableFuture<Boolean> answer(CommunityQuestion question, DataFetchingEnvironment environment) {
        DataLoader<CommunityQuestion, Boolean> loader = environment.getDataLoader(loaderOf(question.kind()));
        return loader.load(question);
    }

    // One loader for each type: with one for all, the questions of a deeper level can arrive while it is being
    // dispatched and are then answered in more than one batch.
    private static String loaderOf(Kind kind) {
        return "communityActions" + kind;
    }
}
