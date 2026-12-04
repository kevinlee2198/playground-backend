package com.wilton.playground.user.controller;

import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserPreferencesController {

    private final UserPreferencesService userPreferencesService;
    private final UserPreferencesRepository userPreferencesRepository;
    private final ConversionService conversionService;

    @Autowired
    public UserPreferencesController(
            UserPreferencesService userPreferencesService,
            UserPreferencesRepository userPreferencesRepository,
            ConversionService conversionService) {
        this.userPreferencesService = userPreferencesService;
        this.userPreferencesRepository = userPreferencesRepository;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "preferences")
    public UserPreferencesGraphQLDto preferences(
            CurrentUserGraphQLDto currentUser, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UserPreferences preferences = userPreferencesService.getByUserId(principal.id());
        return conversionService.convert(preferences, UserPreferencesGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateUserPreferences(
            @Argument UpdateUserPreferencesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpdateUserPreferencesRequest request = conversionService.convert(input, UpdateUserPreferencesRequest.class);
            UserPreferences updated = userPreferencesService.updatePreferences(principal.id(), request);
            UserPreferencesGraphQLDto dto = conversionService.convert(updated, UserPreferencesGraphQLDto.class);
            return new UpdateUserPreferencesResponseGraphQLDto(dto);
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        }
    }

    @BatchMapping(typeName = "User", field = "profileVisibility")
    public Map<UserGraphQLDto, ProfileVisibility> profileVisibility(List<UserGraphQLDto> users) {
        return resolveProfileVisibility(users);
    }

    @BatchMapping(typeName = "User", field = "gameHistoryVisible")
    public Map<UserGraphQLDto, Boolean> gameHistoryVisible(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        Set<Long> visibleIds = userPreferencesService.filterGameHistoryVisible(userIds, principal);
        Map<UserGraphQLDto, Boolean> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, visibleIds.contains(user.getId()));
        }
        return result;
    }

    @BatchMapping(typeName = "CurrentUser", field = "profileVisibility")
    public Map<CurrentUserGraphQLDto, ProfileVisibility> currentUserProfileVisibility(
            List<CurrentUserGraphQLDto> users) {
        return resolveProfileVisibility(users);
    }

    private <T extends UserGraphQLDto> Map<T, ProfileVisibility> resolveProfileVisibility(List<T> users) {
        Set<Long> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<UserPreferences> allPrefs = userPreferencesRepository.findByPlaygroundUser_IdIn(userIds);
        Map<Long, ProfileVisibility> byUserId = new HashMap<>();
        for (UserPreferences prefs : allPrefs) {
            byUserId.put(prefs.getPlaygroundUser().getId(), prefs.getProfileVisibility());
        }
        Map<T, ProfileVisibility> result = new HashMap<>();
        for (T user : users) {
            result.put(user, byUserId.getOrDefault(user.getId(), ProfileVisibility.PUBLIC));
        }
        return result;
    }
}
