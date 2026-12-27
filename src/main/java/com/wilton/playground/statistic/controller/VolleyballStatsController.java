package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class VolleyballStatsController extends AbstractStatisticController<VolleyballStatsGraphQLDto> {

    @Autowired
    VolleyballStatsController(
            StatisticService statisticService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(
                StatCategory.VOLLEYBALL,
                VolleyballStatsGraphQLDto.class,
                statisticService,
                playgroundUserRepository,
                gameService,
                gameGraphQLDtoFactory,
                conversionService,
                hiddenUsers);
    }

    @QueryMapping
    public Window<VolleyballStatsGraphQLDto> volleyballStats(
            @Argument @Valid VolleyballStatsFilterInputGraphQLDto input,
            @Argument List<VolleyballStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return readStats(
                input.gameIds(), input.userIds(), input.shareTokens(), sort, subrange, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "VolleyballStats", field = "user")
    public Map<VolleyballStatsGraphQLDto, Object> user(
            List<VolleyballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "VolleyballStats", field = "game")
    public Map<VolleyballStatsGraphQLDto, GameGraphQLDto> game(
            List<VolleyballStatsGraphQLDto> statDtos, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return batchMapGame(statDtos, principal);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveVolleyballStats(
            @Argument @Valid SaveStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return saveStats(input, principal, blockedUserContext, SaveVolleyballStatsResponseGraphQLDto::new);
    }
}
