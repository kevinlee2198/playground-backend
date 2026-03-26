package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.QueryUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserSearchInputGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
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
    private final PlayerService playerService;
    private final ConversionService conversionService;
    private final UserPreferencesService userPreferencesService;
    private final UserPreferencesRepository userPreferencesRepository;

    @Autowired
    public UserController(
            PlaygroundUserService playgroundUserService,
            PlayerService playerService,
            ConversionService conversionService,
            UserPreferencesService userPreferencesService,
            UserPreferencesRepository userPreferencesRepository) {
        this.playgroundUserService = playgroundUserService;
        this.playerService = playerService;
        this.conversionService = conversionService;
        this.userPreferencesService = userPreferencesService;
        this.userPreferencesRepository = userPreferencesRepository;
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
    public UpdateUserResponseGraphQLDto updateUser(
            @Argument UpdateUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateUserRequest request = conversionService.convert(input, UpdateUserRequest.class);
        PlaygroundUser user = playgroundUserService.updateUser(request, principal);
        return new UpdateUserResponseGraphQLDto(toCurrentUserDto(user, principal.email()));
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

        List<String> userIds = results.stream()
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        if (!userIds.isEmpty()) {
            Map<String, UserPreferences> prefsById = new HashMap<>();
            for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUserIdIn(userIds)) {
                prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
            }
            for (UserGraphQLDto dto : results) {
                UserPreferences prefs = prefsById.get(dto.getId());
                if (prefs != null && !userPreferencesService.isProfileVisibleTo(prefs, principal, dto.getId())) {
                    UserPreferencesService.applyPartialUserMasking(dto);
                }
            }
        }

        return results;
    }

    @BatchMapping(typeName = "HasUser", field = "user")
    public Map<HasUserGraphQLDto, UserGraphQLDto> user(
            List<HasUserGraphQLDto> hasUserSources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds =
                hasUserSources.stream().map(HasUserGraphQLDto::getUserId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<HasUserGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<HasUserGraphQLDto>> hasUserByUserId = new HashMap<>();
        for (HasUserGraphQLDto hasUserGraphQLDto : hasUserSources) {
            hasUserByUserId
                    .computeIfAbsent(hasUserGraphQLDto.getUserId(), unused -> new ArrayList<>())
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

        // Apply partial-user masking for PRIVATE profiles
        List<String> resolvedUserIds = response.values().stream()
                .filter(Objects::nonNull)
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (!resolvedUserIds.isEmpty()) {
            Map<String, UserPreferences> prefsById = new HashMap<>();
            for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUserIdIn(resolvedUserIds)) {
                prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
            }
            for (UserGraphQLDto dto : response.values()) {
                if (dto == null) {
                    continue;
                }
                UserPreferences prefs = prefsById.get(dto.getId());
                if (prefs != null && !userPreferencesService.isProfileVisibleTo(prefs, principal, dto.getId())) {
                    UserPreferencesService.applyPartialUserMasking(dto);
                }
            }
        }

        return response;
    }

    @BatchMapping(typeName = "Player", field = "user")
    public Map<PlayerGraphQLDto, UserGraphQLDto> playerUser(
            List<PlayerGraphQLDto> players, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds = players.stream()
                .map(PlayerGraphQLDto::userId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<PlayerGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        if (userIds.isEmpty()) {
            players.forEach(p -> response.put(p, null));
            return response;
        }

        Scrollable scrollable = Scrollable.unbounded();

        Map<String, List<PlayerGraphQLDto>> playersByUserId = new HashMap<>();
        for (PlayerGraphQLDto player : players) {
            if (player.userId() != null) {
                playersByUserId
                        .computeIfAbsent(player.userId(), unused -> new ArrayList<>())
                        .add(player);
            } else {
                response.put(player, null);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserService.getUsers(userIds, scrollable, principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<PlayerGraphQLDto> sources = playersByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(p -> response.put(p, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        // Apply partial-user masking for PRIVATE profiles (blocked users remain null)
        List<String> resolvedUserIds = response.values().stream()
                .filter(Objects::nonNull)
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (!resolvedUserIds.isEmpty()) {
            Map<String, UserPreferences> prefsById = new HashMap<>();
            for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUserIdIn(resolvedUserIds)) {
                prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
            }
            for (UserGraphQLDto dto : response.values()) {
                if (dto == null) {
                    continue;
                }
                UserPreferences prefs = prefsById.get(dto.getId());
                if (prefs != null && !userPreferencesService.isProfileVisibleTo(prefs, principal, dto.getId())) {
                    UserPreferencesService.applyPartialUserMasking(dto);
                }
            }
        }

        return response;
    }

    @BatchMapping(typeName = "User", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> player(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return getPlayer(users, principal);
    }

    @BatchMapping(typeName = "CurrentUser", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> playerForCurrentUser(
            List<UserGraphQLDto> users, @ContextValue PlaygroundPrincipal principal) {
        return getPlayer(users, principal);
    }

    private Map<UserGraphQLDto, PlayerGraphQLDto> getPlayer(List<UserGraphQLDto> users, PlaygroundPrincipal principal) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<UserGraphQLDto, PlayerGraphQLDto> response = new HashMap<>();
        Map<String, UserGraphQLDto> userByUserId =
                users.stream().collect(Collectors.toMap(UserGraphQLDto::getId, Function.identity()));

        boolean hasNext;
        do {
            Window<Player> players = playerService.getPlayersForUsers(userIds, scrollable, principal);
            for (Player player : players) {
                response.put(
                        userByUserId.get(player.getPlaygroundUser().getId()),
                        conversionService.convert(player, PlayerGraphQLDto.class));
            }

            hasNext = players.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(players.positionAt(players.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
