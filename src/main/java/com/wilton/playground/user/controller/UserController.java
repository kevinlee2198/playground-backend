package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.QueryUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateAthleticProfileInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateAthleticProfileResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserSearchInputGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateAthleticProfileRequest;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
public class UserController {
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    public UserController(
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            UserPreferencesService userPreferencesService) {
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.userPreferencesService = userPreferencesService;
    }

    @QueryMapping
    public UserGraphQLDto user(
            @Argument QueryUserInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        PlaygroundUser user = input.id() != null
                ? playgroundUserService.getUserStrict(input.id(), principal)
                : playgroundUserService.getUserByUsernameStrict(input.username(), principal);
        if (blockedUserContext != null && blockedUserContext.isBlocked(user.getId())) {
            return null;
        }
        UserGraphQLDto dto = conversionService.convert(user, UserGraphQLDto.class);
        UserPreferences prefs = userPreferencesService.getByUserId(user.getId());
        if (!userPreferencesService.isProfileVisibleTo(prefs, principal, user.getId())) {
            UserPreferencesService.applyPartialUserMasking(dto);
        }
        return dto;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public CurrentUserGraphQLDto me(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        PlaygroundUser user = playgroundUserService.getUserStrict(principal.id(), principal);
        return toCurrentUserDto(user, principal.email());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateUser(
            @Argument UpdateUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpdateUserRequest request = conversionService.convert(input, UpdateUserRequest.class);
            PlaygroundUser user = playgroundUserService.updateUser(request, principal);
            return new UpdateUserResponseGraphQLDto(toCurrentUserDto(user, principal.email()));
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateAthleticProfileResponseGraphQLDto updateAthleticProfile(
            @Argument UpdateAthleticProfileInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateAthleticProfileRequest request = conversionService.convert(input, UpdateAthleticProfileRequest.class);
        PlaygroundUser user = playgroundUserService.updateAthleticProfile(request, principal);
        return new UpdateAthleticProfileResponseGraphQLDto(toCurrentUserDto(user, principal.email()));
    }

    private CurrentUserGraphQLDto toCurrentUserDto(PlaygroundUser user, String email) {
        CurrentUserGraphQLDto dto = new CurrentUserGraphQLDto();
        dto.setId(user.getId());
        dto.setUsername(user.getUsername());
        dto.setFirstName(user.getFirstName());
        dto.setLastName(user.getLastName());
        dto.setDisplayName(user.getDisplayName());
        dto.setBiography(user.getBiography());
        dto.setEmail(email);
        dto.setBirthDate(user.getBirthDate());
        dto.setHeight(user.getHeight());
        dto.setWeight(user.getWeight());
        dto.setAthleticProfileVisibility(user.getAthleticProfileVisibility());
        return dto;
    }

    @QueryMapping
    public Window<UserGraphQLDto> searchUsers(
            @Argument UserSearchInputGraphQLDto input,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id");

        Window<UserGraphQLDto> results = playgroundUserService
                .searchUsers(input.query(), new Scrollable(position, limit, sort), principal, blockedUserContext)
                .map(user -> conversionService.convert(user, UserGraphQLDto.class));

        userPreferencesService.applyBatchMasking(results.getContent(), principal);

        return results;
    }

    @BatchMapping(typeName = "HasUser", field = "user")
    public Map<HasUserGraphQLDto, UserGraphQLDto> user(
            List<HasUserGraphQLDto> hasUserSources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> userIds =
                hasUserSources.stream().map(HasUserGraphQLDto::getUserId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<HasUserGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<Long, List<HasUserGraphQLDto>> hasUserByUserId = new HashMap<>();
        for (HasUserGraphQLDto hasUserGraphQLDto : hasUserSources) {
            hasUserByUserId
                    .computeIfAbsent(hasUserGraphQLDto.getUserId(), _ -> new ArrayList<>())
                    .add(hasUserGraphQLDto);
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserService.getUsers(userIds, scrollable, principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<HasUserGraphQLDto> sources = hasUserByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(hasUser -> response.put(hasUser, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        userPreferencesService.applyBatchMasking(response.values(), principal);

        return response;
    }
}
