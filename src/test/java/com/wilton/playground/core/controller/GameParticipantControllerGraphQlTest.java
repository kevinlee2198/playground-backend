package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameParticipantController.class, GameController.class})
class GameParticipantControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private UserRosterCommands userRosterCommands;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameRepository gameRepository;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @Test
    void addSide_with101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(addSide(101), "addSide");
        verifyNoInteractions(userRosterCommands);
    }

    @Test
    void addSide_with100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.createSide(any(), eq(principal))).thenThrow(new GameReadOnlyException());

        assertStoppedByTheService(addSide(100), "addSide");
        verify(userRosterCommands)
                .createSide(argThat(request -> request.userIds().size() == 100), eq(principal));
    }

    @Test
    void removeAthletes_with101Athletes_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(removeAthletes(101), "removeAthletes");
        verifyNoInteractions(gameParticipantService);
    }

    @Test
    void removeAthletes_with100Athletes_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        doThrow(new GameReadOnlyException()).when(gameParticipantService).removeAthletes(eq(7L), any(), eq(principal));

        assertStoppedByTheService(removeAthletes(100), "removeAthletes");
        verify(gameParticipantService).removeAthletes(eq(7L), argThat(ids -> ids.size() == 100), eq(principal));
    }

    private static String addSide(int userCount) {
        return "addSide(input: { requestId: \"%s\", gameId: 7, name: \"Team\", userIds: [ %s ] })"
                .formatted(UUID.randomUUID(), ids(userCount));
    }

    private static String removeAthletes(int athleteCount) {
        return "removeAthletes(input: { gameId: 7, athleteIds: [ %s ] })".formatted(ids(athleteCount));
    }

    private static String ids(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(Integer::toString).collect(Collectors.joining(", "));
    }

    private void assertTopLevelBadRequest(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path(field)
                .pathDoesNotExist();
    }

    private void assertStoppedByTheService(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).hasSize(1))
                .path(field)
                .pathDoesNotExist();
    }

    @Test
    void selfRemovedUsers_plannedGame_emptyWithoutAServiceCall() {
        setAuthentication(TestConstants.principal(1L));
        stubGame();

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id } } }")
                .execute()
                .path("game.selfRemovedUsers")
                .entityList(Object.class)
                .hasSize(0);
        verify(gameParticipantService, never()).getSelfRemovedUserIds(any(), any());
        verifyNoInteractions(playgroundUserService);
    }

    @Test
    void selfRemovedUsers_blockedUser_isLeftOut() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 9L);
        stubGame().setRecording(new GameRecordingGraphQLDto(1L, 1L, Instant.parse("2026-03-10T10:00:00Z")));
        when(gameParticipantService.getSelfRemovedUserIds(Set.of(1L), principal))
                .thenReturn(Map.of(1L, List.of(7L, 9L)));
        PlaygroundUser kept = stubUser(7L);
        when(playgroundUserService.getUsers(eq(Set.of(7L)), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(kept), ScrollPosition::offset, false));

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id } } }")
                .execute()
                .path("game.selfRemovedUsers[*].id")
                .entityList(String.class)
                .containsExactly("7");
        verify(playgroundUserService).getUsers(eq(Set.of(7L)), any(Scrollable.class), eq(principal));
    }

    @Test
    void selfRemovedUsers_threeLeavers_allReturnedAscending_fromOneWindowAsLargeAsTheIds() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(1L);
        stubGame().setRecording(new GameRecordingGraphQLDto(1L, 1L, Instant.parse("2026-03-10T10:00:00Z")));
        when(gameParticipantService.getSelfRemovedUserIds(Set.of(1L), principal))
                .thenReturn(Map.of(1L, List.of(5L, 7L, 9L)));
        List<PlaygroundUser> users = List.of(stubUser(5L), stubUser(7L), stubUser(9L));
        when(playgroundUserService.getUsers(eq(Set.of(5L, 7L, 9L)), any(Scrollable.class), eq(principal)))
                .thenAnswer(invocation -> {
                    int size = invocation.<Scrollable>getArgument(1).limit().max();
                    return Window.from(
                            users.subList(0, Math.min(size, users.size())),
                            ScrollPosition::offset,
                            size < users.size());
                });

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id } } }")
                .execute()
                .path("game.selfRemovedUsers[*].id")
                .entityList(String.class)
                .containsExactly("5", "7", "9");
        ArgumentCaptor<Scrollable> window = ArgumentCaptor.forClass(Scrollable.class);
        verify(playgroundUserService).getUsers(eq(Set.of(5L, 7L, 9L)), window.capture(), eq(principal));
        assertThat(window.getValue().limit().max()).isEqualTo(3);
    }

    private PlaygroundUser stubUser(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        UserGraphQLDto userDto = new UserGraphQLDto();
        userDto.setId(id);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);
        return user;
    }

    private GameGraphQLDto stubGame() {
        Game game = new Game();
        game.setId(1L);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PRIVATE);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setParticipationType(ParticipationType.TEAM);
        when(gameService.getGameStrict(eq(1L), any(), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
        return gameDto;
    }
}
