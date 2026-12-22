package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.InvalidSportTypeError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.PickleballStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.PickleballStatsService;
import com.wilton.playground.statistic.service.dto.PickleballStatsSaveRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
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
public class PickleballStatsController extends AbstractStatisticController {
    private final PickleballStatsService pickleballStatsService;

    @Autowired
    public PickleballStatsController(
            PickleballStatsService pickleballStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.pickleballStatsService = pickleballStatsService;
    }

    @QueryMapping
    public Window<PickleballStatsGraphQLDto> pickleballStats(
            @Argument @Valid PickleballStatsFilterInputGraphQLDto input,
            @Argument List<PickleballStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<PickleballStats> stats = pickleballStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(stat -> conversionService.convert(stat, PickleballStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "PickleballStats", field = "user")
    public Map<PickleballStatsGraphQLDto, Object> user(
            List<PickleballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "PickleballStats", field = "game")
    public Map<PickleballStatsGraphQLDto, GameGraphQLDto> game(
            List<PickleballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object savePickleballStats(
            @Argument SavePickleballStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            PickleballStatsSaveRequest request = conversionService.convert(input, PickleballStatsSaveRequest.class);
            PickleballStats stats = pickleballStatsService.saveStats(request, principal, blockedUserContext);
            return new SavePickleballStatsResponseGraphQLDto(
                    conversionService.convert(stats, PickleballStatsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object savePickleballStatsBulk(
            @Argument SavePickleballStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<PickleballStatsSaveRequest> saveRequests = input.stats().stream()
                    .map(dto -> conversionService.convert(dto, PickleballStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<PickleballStats> stats =
                    pickleballStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SavePickleballStatsBulkResponseGraphQLDto(stats.stream()
                    .map(stat -> conversionService.convert(stat, PickleballStatsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }
}
