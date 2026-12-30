package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.CommunityAction;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.GroupAction;
import com.wilton.playground.league.shared.service.LeagueAction;
import com.wilton.playground.league.shared.service.MemberAction;
import com.wilton.playground.league.shared.service.MemberQuestion;
import com.wilton.playground.league.shared.service.OrganizationAction;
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

    private static final String MEMBER_ACTIONS = "memberActions";

    @Autowired
    CommunityActionController(CommunityActions communityActions, BatchLoaderRegistry batchLoaderRegistry) {
        for (CommunityKind kind : CommunityKind.values()) {
            batchLoaderRegistry
                    .<CommunityQuestion, Boolean>forName(loaderOf(kind))
                    .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(
                            () -> communityActions.can(questions, SecurityUtil.principalIn(environment.getContext()))));
        }
        batchLoaderRegistry
                .<MemberQuestion, Boolean>forName(MEMBER_ACTIONS)
                .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(() ->
                        communityActions.canOnMembers(questions, SecurityUtil.principalIn(environment.getContext()))));
    }

    @SchemaMapping(typeName = "League", field = "can")
    public CompletableFuture<Boolean> leagueCan(
            LeagueGraphQLDto league, @Argument LeagueAction action, DataFetchingEnvironment environment) {
        return answer(CommunityKind.LEAGUE, league, action, environment);
    }

    @SchemaMapping(typeName = "Group", field = "can")
    public CompletableFuture<Boolean> groupCan(
            GroupGraphQLDto group, @Argument GroupAction action, DataFetchingEnvironment environment) {
        return answer(CommunityKind.GROUP, group, action, environment);
    }

    @SchemaMapping(typeName = "Organization", field = "can")
    public CompletableFuture<Boolean> organizationCan(
            OrganizationGraphQLDto organization,
            @Argument OrganizationAction action,
            DataFetchingEnvironment environment) {
        return answer(CommunityKind.ORGANIZATION, organization, action, environment);
    }

    @SchemaMapping(typeName = "Member", field = "can")
    public CompletableFuture<Boolean> memberCan(
            MemberGraphQLDto member, @Argument MemberAction action, DataFetchingEnvironment environment) {
        DataLoader<MemberQuestion, Boolean> loader = environment.getDataLoader(MEMBER_ACTIONS);
        return loader.load(new MemberQuestion(member.id(), action));
    }

    private static CompletableFuture<Boolean> answer(
            CommunityKind kind,
            CommunityGraphQLDto community,
            CommunityAction action,
            DataFetchingEnvironment environment) {
        DataLoader<CommunityQuestion, Boolean> loader = environment.getDataLoader(loaderOf(kind));
        return loader.load(new CommunityQuestion(community.getId(), action));
    }

    // One loader for each type: with one for all, the questions of a deeper level can arrive while it is being
    // dispatched and are then answered in more than one batch.
    private static String loaderOf(CommunityKind kind) {
        return "communityActions" + kind;
    }
}
