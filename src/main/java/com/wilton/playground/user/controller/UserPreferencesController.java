package com.wilton.playground.user.controller;

import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserPreferencesController {

    private final UserPreferencesService userPreferencesService;
    private final ConversionService conversionService;

    @Autowired
    public UserPreferencesController(
            UserPreferencesService userPreferencesService, ConversionService conversionService) {
        this.userPreferencesService = userPreferencesService;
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
    public UpdateUserPreferencesResponseGraphQLDto updateUserPreferences(
            @Argument UpdateUserPreferencesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateUserPreferencesRequest request = conversionService.convert(input, UpdateUserPreferencesRequest.class);
        UserPreferences updated = userPreferencesService.updatePreferences(principal.id(), request);
        UserPreferencesGraphQLDto dto = conversionService.convert(updated, UserPreferencesGraphQLDto.class);
        return new UpdateUserPreferencesResponseGraphQLDto(dto);
    }
}
