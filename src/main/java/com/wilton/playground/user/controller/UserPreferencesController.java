package com.wilton.playground.user.controller;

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
import graphql.GraphQLContext;
import graphql.schema.DataFetchingEnvironment;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class UserPreferencesController {

    private static final String PROFILE_VISIBLE_LOADER = "profileVisible";
    private static final String ATHLETIC_PROFILE_VISIBLE_LOADER = "athleticProfileVisible";
    private static final String PRINCIPAL_CONTEXT_KEY = "principal";

    private final UserPreferencesService userPreferencesService;
    private final UserPreferencesRepository userPreferencesRepository;
    private final ConversionService conversionService;

    @Autowired
    UserPreferencesController(
            UserPreferencesService userPreferencesService,
            UserPreferencesRepository userPreferencesRepository,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.userPreferencesService = userPreferencesService;
        this.userPreferencesRepository = userPreferencesRepository;
        this.conversionService = conversionService;
        registerVisibilityLoader(
                batchLoaderRegistry, PROFILE_VISIBLE_LOADER, userPreferencesService::filterProfileVisible);
        registerVisibilityLoader(
                batchLoaderRegistry,
                ATHLETIC_PROFILE_VISIBLE_LOADER,
                userPreferencesService::filterAthleticProfileVisible);
    }

    private static void registerVisibilityLoader(
            BatchLoaderRegistry batchLoaderRegistry,
            String name,
            BiFunction<Collection<Long>, PlaygroundPrincipal, Set<Long>> visibleIds) {
        batchLoaderRegistry
                .<UserGraphQLDto, Boolean>forName(name)
                .registerMappedBatchLoader((users, environment) -> Mono.fromCallable(() -> visibleByUser(
                        users,
                        visibleIds,
                        environment.<GraphQLContext>getContext().get(PRINCIPAL_CONTEXT_KEY))));
    }

    private static Map<UserGraphQLDto, Boolean> visibleByUser(
            Set<UserGraphQLDto> users,
            BiFunction<Collection<Long>, PlaygroundPrincipal, Set<Long>> visibleIds,
            PlaygroundPrincipal principal) {
        Set<Long> userIds = users.stream()
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> visible = visibleIds.apply(userIds, principal);
        Map<UserGraphQLDto, Boolean> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, user.getId() != null && visible.contains(user.getId()));
        }
        return result;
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
        UpdateUserPreferencesRequest request = conversionService.convert(input, UpdateUserPreferencesRequest.class);
        UserPreferences updated = userPreferencesService.updatePreferences(principal.id(), request);
        UserPreferencesGraphQLDto dto = conversionService.convert(updated, UserPreferencesGraphQLDto.class);
        return new UpdateUserPreferencesResponseGraphQLDto(dto);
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

    @SchemaMapping(typeName = "User", field = "profileVisible")
    public CompletableFuture<Boolean> profileVisible(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return isVisible(PROFILE_VISIBLE_LOADER, user, environment);
    }

    @SchemaMapping(typeName = "User", field = "firstName")
    public CompletableFuture<String> firstName(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifProfileVisible(user, environment, UserGraphQLDto::getFirstName);
    }

    @SchemaMapping(typeName = "User", field = "lastName")
    public CompletableFuture<String> lastName(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifProfileVisible(user, environment, UserGraphQLDto::getLastName);
    }

    @SchemaMapping(typeName = "User", field = "biography")
    public CompletableFuture<String> biography(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifProfileVisible(user, environment, UserGraphQLDto::getBiography);
    }

    @SchemaMapping(typeName = "User", field = "birthDate")
    public CompletableFuture<LocalDate> birthDate(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifVisible(ATHLETIC_PROFILE_VISIBLE_LOADER, user, environment, UserGraphQLDto::getBirthDate);
    }

    @SchemaMapping(typeName = "User", field = "age")
    public CompletableFuture<Integer> age(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifVisible(ATHLETIC_PROFILE_VISIBLE_LOADER, user, environment, UserGraphQLDto::getAge);
    }

    @SchemaMapping(typeName = "User", field = "height")
    public CompletableFuture<Float> height(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifVisible(ATHLETIC_PROFILE_VISIBLE_LOADER, user, environment, UserGraphQLDto::getHeight);
    }

    @SchemaMapping(typeName = "User", field = "weight")
    public CompletableFuture<Float> weight(UserGraphQLDto user, DataFetchingEnvironment environment) {
        return ifVisible(ATHLETIC_PROFILE_VISIBLE_LOADER, user, environment, UserGraphQLDto::getWeight);
    }

    static <T> CompletableFuture<T> ifProfileVisible(
            UserGraphQLDto user, DataFetchingEnvironment environment, Function<UserGraphQLDto, T> field) {
        return ifVisible(PROFILE_VISIBLE_LOADER, user, environment, field);
    }

    private static <T> CompletableFuture<T> ifVisible(
            String loaderName,
            UserGraphQLDto user,
            DataFetchingEnvironment environment,
            Function<UserGraphQLDto, T> field) {
        return isVisible(loaderName, user, environment).thenApply(visible -> visible ? field.apply(user) : null);
    }

    private static CompletableFuture<Boolean> isVisible(
            String loaderName, UserGraphQLDto user, DataFetchingEnvironment environment) {
        DataLoader<UserGraphQLDto, Boolean> loader = environment.getDataLoader(loaderName);
        return loader.load(user);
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
