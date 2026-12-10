package com.wilton.playground.core.controller;

import static com.wilton.playground.core.controller.BlockedUserRedaction.redactIfBlocked;

import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.controller.dto.error.RateLimitedError;
import com.wilton.playground.common.controller.dto.error.UserNotFoundError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.error.InvalidSportConfigError;
import com.wilton.playground.core.controller.dto.error.PlayerNotAddableError;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.service.GameRecordingService;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.exception.InvalidSportConfigException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameRecordingController {

    private static final String RECORD_REQUEST_INDEX = "game_record_request_uidx";

    private final GameRecordingService gameRecordingService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final PlaygroundUserService playgroundUserService;

    @Autowired
    public GameRecordingController(
            GameRecordingService gameRecordingService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            PlaygroundUserService playgroundUserService) {
        this.gameRecordingService = gameRecordingService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.playgroundUserService = playgroundUserService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object logGame(
            @Argument @Valid LogGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LogGameRequest request = conversionService.convert(input, LogGameRequest.class);
        try {
            return response(gameRecordingService.logGame(request, principal));
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        } catch (InvalidSportConfigException e) {
            return new InvalidSportConfigError(e.getMessage());
        } catch (ResourceNotFoundException e) {
            if (!"user".equals(e.getResourceName())) {
                throw e;
            }
            return new UserNotFoundError("This account doesn't exist.", (Long) e.getFieldValue());
        } catch (PlayerNotAddableException e) {
            return new PlayerNotAddableError(e.getMessage(), e.getUserIds());
        } catch (RateLimitExceededException e) {
            return new RateLimitedError(e.getMessage(), e.getRetryAfterSeconds());
        } catch (DataIntegrityViolationException e) {
            if (!violatesTheRecordRequestIndex(e)) {
                throw e;
            }
            return gameRecordingService
                    .findLoggedGame(principal.id(), request.requestId(), principal)
                    .map(this::response)
                    .orElseThrow(() -> e);
        }
    }

    private LogGameResponseGraphQLDto response(Game game) {
        return new LogGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    private static boolean violatesTheRecordRequestIndex(DataIntegrityViolationException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return RECORD_REQUEST_INDEX.equals(violation.getConstraintName());
            }
        }
        return false;
    }

    @BatchMapping(typeName = "GameRecording", field = "recordedBy")
    public Map<GameRecordingGraphQLDto, UserGraphQLDto> recordedBy(
            List<GameRecordingGraphQLDto> recordings,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> userIds = recordings.stream()
                .map(GameRecordingGraphQLDto::recordedById)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, UserGraphQLDto> usersById = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (PlaygroundUser user :
                    playgroundUserService.getUsers(userIds, Scrollable.ofSize(userIds.size()), principal)) {
                UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
                usersById.put(
                        user.getId(),
                        blockedUserContext != null ? redactIfBlocked(userDto, blockedUserContext) : userDto);
            }
        }

        Map<GameRecordingGraphQLDto, UserGraphQLDto> result = new HashMap<>();
        for (GameRecordingGraphQLDto recording : recordings) {
            result.put(recording, usersById.get(recording.recordedById()));
        }
        return result;
    }
}
