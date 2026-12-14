package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.converter.LogGameInputGraphQLDtoToLogGameRequest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.service.GameRecordingService;
import com.wilton.playground.core.service.dto.GamePlayerRequest;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.dto.LogGameRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.exception.InvalidSportConfigException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameRecordingController.class)
class GameRecordingControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String REQUEST_ID = "0b6f0c4e-8d1a-4c3e-9a57-2f1d6c9e4b11";
    private static final String TWO_SIDES =
            "[{ players: [{ userId: \"1\" }] }, { players: [{ newGuestName: \"Dave\" }] }]";
    private static final String TENNIS_SINGLES = "{ tennis: { format: SINGLES } }";

    @MockitoBean
    private GameRecordingService gameRecordingService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @BeforeEach
    void setUp() {
        when(conversionService.convert(any(LogGameInputGraphQLDto.class), eq(LogGameRequest.class)))
                .thenAnswer(inv -> new LogGameInputGraphQLDtoToLogGameRequest().convert(inv.getArgument(0)));
    }

    @Test
    void logGame_returnsLogGameResponse() {
        setAuthentication(principal);
        stubLoggedGame(null);

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, "description: \"Sunday hit\""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("LogGameResponse")
                .path("logGame.game.id")
                .entity(String.class)
                .isEqualTo("30")
                .path("logGame.game.origin")
                .entity(String.class)
                .isEqualTo("LOGGED")
                .path("logGame.game.startDay")
                .entity(String.class)
                .isEqualTo("2026-06-14")
                .path("logGame.game.scoreRecorded")
                .entity(Boolean.class)
                .isEqualTo(false);

        ArgumentCaptor<LogGameRequest> request = ArgumentCaptor.forClass(LogGameRequest.class);
        verify(gameRecordingService).logGame(request.capture(), eq(principal));
        LogGameRequest sent = request.getValue();
        assertThat(sent.requestId()).isEqualTo(UUID.fromString(REQUEST_ID));
        assertThat(sent.sportType()).isEqualTo(SportType.TENNIS);
        assertThat(sent.metadata()).isEqualTo(new TennisGameMetadataRequest(TennisFormat.SINGLES, null, null));
        assertThat(sent.start()).isEqualTo(new GameStart(LocalDate.of(2026, 6, 14), null, "America/Chicago"));
        assertThat(sent.sides()).hasSize(2);
        assertThat(sent.sides().get(0).players()).containsExactly(new GamePlayerRequest(1L, null, null));
        assertThat(sent.sides().get(1).players()).containsExactly(new GamePlayerRequest(null, null, "Dave"));
        assertThat(sent.description()).isEqualTo("Sunday hit");
        assertThat(sent.location()).isNull();
        assertThat(sent.visibility()).isEqualTo(GameVisibility.PRIVATE);
    }

    @Test
    void logGame_invalidInput_mapsToInvalidInputErrorWithFieldAndCode() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new InvalidInputException("sides[1].players[0].userId", "DUPLICATE_PLAYER"));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidInputError")
                .path("logGame.field")
                .entity(String.class)
                .isEqualTo("sides[1].players[0].userId")
                .path("logGame.code")
                .entity(String.class)
                .isEqualTo("DUPLICATE_PLAYER")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("This person is already in this game.");
    }

    @Test
    void logGame_userNotFound_fixedMessage_withTheId() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("user", "id", 8L));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("UserNotFoundError")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("This account doesn't exist.")
                .path("logGame.userId")
                .entity(String.class)
                .isEqualTo("8");
    }

    @Test
    void logGame_anotherResourceNotFound_isTopLevelNotFound_notUserNotFoundError() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 1L));

        expectTopLevelError(logGame(REQUEST_ID, TWO_SIDES, ""), "NOT_FOUND");
    }

    @Test
    void logGame_playerNotAddable_maps() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new PlayerNotAddableException(Set.of(9L, 8L)));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("PlayerNotAddableError")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("These accounts can't be added to this game.")
                .path("logGame.userIds")
                .entityList(String.class)
                .containsExactly("8", "9");
    }

    @Test
    void logGame_invalidSportConfig_mapsToInvalidSportConfigError() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new InvalidSportConfigException("Unsupported tennis setup"));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidSportConfigError")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("Unsupported tennis setup");
    }

    @Test
    void logGame_rateLimited_mapsToRateLimitedError() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new RateLimitExceededException(
                        "You have logged too many games in the last hour. Please try again later.", 3600));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitedError")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("You have logged too many games in the last hour. Please try again later.")
                .path("logGame.retryAfterSeconds")
                .entity(Integer.class)
                .isEqualTo(3600);
    }

    @Test
    void uniqueViolationOnRecordRequestIndex_returnsTheReReadGame() {
        setAuthentication(principal);
        Game game = stubLoggedGame(null);
        when(gameRecordingService.logGame(any(), eq(principal))).thenThrow(uniqueViolation("game_record_request_uidx"));
        when(gameRecordingService.findLoggedGame(1L, UUID.fromString(REQUEST_ID), principal))
                .thenReturn(Optional.of(game));

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("LogGameResponse")
                .path("logGame.game.id")
                .entity(String.class)
                .isEqualTo("30");
    }

    @Test
    void uniqueViolationOnAnotherConstraint_isRethrown() {
        setAuthentication(principal);
        Game game = stubLoggedGame(null);
        when(gameRecordingService.logGame(any(), eq(principal))).thenThrow(uniqueViolation("location_address_uq"));
        when(gameRecordingService.findLoggedGame(any(), any(), any())).thenReturn(Optional.of(game));

        expectTopLevelError(logGame(REQUEST_ID, TWO_SIDES, ""), "BAD_REQUEST");
        verify(gameRecordingService, never()).findLoggedGame(any(), any(), any());
    }

    @Test
    void uniqueViolation_reReadEmpty_isRethrown() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal))).thenThrow(uniqueViolation("game_record_request_uidx"));
        when(gameRecordingService.findLoggedGame(1L, UUID.fromString(REQUEST_ID), principal))
                .thenReturn(Optional.empty());

        expectTopLevelError(logGame(REQUEST_ID, TWO_SIDES, ""), "BAD_REQUEST");
    }

    @Test
    void logGame_unrelatedIllegalArgument_isTopLevelBadRequest_notASportError() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new IllegalArgumentException("something else"));

        expectTopLevelError(logGame(REQUEST_ID, TWO_SIDES, ""), "BAD_REQUEST");
    }

    @Test
    void logGame_requestIdNotAUuid_isBadRequest_serviceNotCalled() {
        setAuthentication(principal);

        expectBadRequest(logGame("not-a-uuid", TWO_SIDES, ""));
    }

    @Test
    void logGame_threeSides_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(
                REQUEST_ID,
                "[{ players: [{ userId: \"1\" }] }, { players: [{ newGuestName: \"Dave\" }] },"
                        + " { players: [{ newGuestName: \"Ann\" }] }]",
                ""));
    }

    @Test
    void logGame_guestName51_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(
                REQUEST_ID,
                "[{ players: [{ userId: \"1\" }] }, { players: [{ newGuestName: \"%s\" }] }]".formatted("g".repeat(51)),
                ""));
    }

    @Test
    void logGame_guestNameOnlySpaces_reachesTheService() {
        setAuthentication(principal);
        stubLoggedGame(null);

        graphQlTester
                .document(logGame(
                        REQUEST_ID, "[{ players: [{ userId: \"1\" }] }, { players: [{ newGuestName: \"   \" }] }]", ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("LogGameResponse");

        ArgumentCaptor<LogGameRequest> request = ArgumentCaptor.forClass(LogGameRequest.class);
        verify(gameRecordingService).logGame(request.capture(), eq(principal));
        assertThat(request.getValue().sides().get(1).players())
                .containsExactly(new GamePlayerRequest(null, null, "   "));
    }

    @Test
    void logGame_guestId_reachesTheRequest() {
        setAuthentication(principal);
        stubLoggedGame(null);

        graphQlTester
                .document(logGame(
                        REQUEST_ID, "[{ players: [{ userId: \"1\" }] }, { players: [{ guestId: \"12\" }] }]", ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("LogGameResponse");

        ArgumentCaptor<LogGameRequest> request = ArgumentCaptor.forClass(LogGameRequest.class);
        verify(gameRecordingService).logGame(request.capture(), eq(principal));
        assertThat(request.getValue().sides().get(1).players()).containsExactly(new GamePlayerRequest(null, 12L, null));
    }

    @Test
    void logGame_guestNotFound_invalidInputError_fixedMessage() {
        setAuthentication(principal);
        when(gameRecordingService.logGame(any(), eq(principal)))
                .thenThrow(new InvalidInputException("sides[1].players[0].guestId", "GUEST_NOT_FOUND"));

        graphQlTester
                .document(logGame(
                        REQUEST_ID, "[{ players: [{ userId: \"1\" }] }, { players: [{ guestId: \"12\" }] }]", ""))
                .execute()
                .path("logGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidInputError")
                .path("logGame.field")
                .entity(String.class)
                .isEqualTo("sides[1].players[0].guestId")
                .path("logGame.code")
                .entity(String.class)
                .isEqualTo("GUEST_NOT_FOUND")
                .path("logGame.message")
                .entity(String.class)
                .isEqualTo("This isn't one of your guests.");
    }

    @Test
    void logGame_guestIdAndNewGuestNameTogether_oneOfRefused() {
        setAuthentication(principal);

        graphQlTester
                .document(logGame(
                        REQUEST_ID,
                        "[{ players: [{ userId: \"1\" }] }, { players: [{ guestId: \"12\", newGuestName: \"Ann\" }] }]",
                        ""))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "ValidationError".equals(error.getErrorType().toString())
                        && error.getMessage() != null
                        && error.getMessage()
                                .contains("Exactly one key must be specified for OneOf type 'GamePlayerInput'."))
                .verify()
                .path("logGame")
                .pathDoesNotExist();
        verifyNoInteractions(gameRecordingService, conversionService);
    }

    @Test
    void logGame_caption1001_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(REQUEST_ID, TWO_SIDES, "description: \"%s\"".formatted("c".repeat(1001))));
    }

    @Test
    void logGame_51PlayersOnASide_isBadRequest() {
        setAuthentication(principal);
        String guests = IntStream.range(0, 51)
                .mapToObj(i -> "{ newGuestName: \"g%d\" }".formatted(i))
                .collect(Collectors.joining(", "));

        expectBadRequest(
                logGame(REQUEST_ID, "[{ players: [{ userId: \"1\" }] }, { players: [%s] }]".formatted(guests), ""));
    }

    @Test
    void logGame_sideName51_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(
                REQUEST_ID,
                "[{ players: [{ userId: \"1\" }] }, { name: \"%s\", players: [{ newGuestName: \"Dave\" }] }]"
                        .formatted("n".repeat(51)),
                ""));
    }

    @Test
    void logGame_blankTimeZone_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(REQUEST_ID, TENNIS_SINGLES, startIn(""), TWO_SIDES, ""));
    }

    @Test
    void logGame_timeZone65_isBadRequest() {
        setAuthentication(principal);

        expectBadRequest(logGame(REQUEST_ID, TENNIS_SINGLES, startIn("z".repeat(65)), TWO_SIDES, ""));
    }

    @Test
    void logGame_emptyPlayer_isValidationError() {
        setAuthentication(principal);

        expectValidationError(
                logGame(REQUEST_ID, "[{ players: [{}] }, { players: [{ newGuestName: \"Dave\" }] }]", ""));
    }

    @Test
    void logGame_playerWithUserIdAndGuestName_isValidationError() {
        setAuthentication(principal);

        expectValidationError(logGame(
                REQUEST_ID,
                "[{ players: [{ userId: \"1\", newGuestName: \"Ann\" }] }, { players: [{ newGuestName: \"Dave\" }] }]",
                ""));
    }

    @Test
    void logGame_emptySport_isValidationError() {
        setAuthentication(principal);

        expectValidationError(logGame(REQUEST_ID, "{}", startIn("America/Chicago"), TWO_SIDES, ""));
    }

    @Test
    void logGame_twoSports_isValidationError() {
        setAuthentication(principal);

        expectValidationError(logGame(
                REQUEST_ID,
                "{ tennis: { format: SINGLES }, basketball: { format: FIVE_ON_FIVE } }",
                startIn("America/Chicago"),
                TWO_SIDES,
                ""));
    }

    @Test
    void logGame_anonymous_isUnauthorized() {
        expectTopLevelError(logGame(REQUEST_ID, TWO_SIDES, ""), "UNAUTHORIZED");
        verifyNoInteractions(gameRecordingService);
    }

    @Test
    void recording_recordedBy_blockedUser_isRedactedToId() {
        setAuthentication(principal);
        stubBlockedUser(1L, 9L);
        stubLoggedGame(new GameRecordingGraphQLDto(30L, 9L, Instant.parse("2026-06-15T12:00:00Z")));
        PlaygroundUser recorder = new PlaygroundUser();
        recorder.setId(9L);
        UserGraphQLDto recorderDto = new UserGraphQLDto();
        recorderDto.setId(9L);
        recorderDto.setFirstName("Ann");
        when(playgroundUserService.getUsers(eq(Set.of(9L)), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(recorder), ScrollPosition::offset, false));
        when(conversionService.convert(recorder, UserGraphQLDto.class)).thenReturn(recorderDto);

        graphQlTester
                .document(logGame(REQUEST_ID, TWO_SIDES, ""))
                .execute()
                .path("logGame.game.recording.recordedAt")
                .entity(String.class)
                .isEqualTo("2026-06-15T12:00:00Z")
                .path("logGame.game.recording.recordedBy.id")
                .entity(String.class)
                .isEqualTo("9")
                .path("logGame.game.recording.recordedBy.firstName")
                .valueIsNull();
    }

    private Game stubLoggedGame(GameRecordingGraphQLDto recording) {
        Game game = new Game();
        game.setId(30L);
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(30L);
        dto.setSportType(SportType.TENNIS);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-06-14T05:00:00Z"));
        dto.setVisibility(GameVisibility.PRIVATE);
        dto.setStatEntryMode(StatEntryMode.SELF_REPORT);
        dto.setOrigin(GameOrigin.LOGGED);
        dto.setStartDay(LocalDate.of(2026, 6, 14));
        dto.setScoreRecorded(false);
        dto.setRecording(recording);
        when(gameRecordingService.logGame(any(), eq(principal))).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);
        return game;
    }

    private static DataIntegrityViolationException uniqueViolation(String constraint) {
        return new DataIntegrityViolationException(
                "could not execute statement",
                new ConstraintViolationException(
                        "could not execute statement", new SQLException("duplicate key", "23505"), constraint));
    }

    private void expectBadRequest(String document) {
        expectTopLevelError(document, "BAD_REQUEST");
        verifyNoInteractions(gameRecordingService);
    }

    private void expectValidationError(String document) {
        expectTopLevelError(document, "ValidationError");
        verifyNoInteractions(gameRecordingService, conversionService);
    }

    private void expectTopLevelError(String document, String errorType) {
        graphQlTester
                .document(document)
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && errorType.equals(error.getErrorType().toString()))
                .verify()
                .path("logGame")
                .pathDoesNotExist();
    }

    private static String logGame(String requestId, String sides, String extra) {
        return logGame(requestId, TENNIS_SINGLES, startIn("America/Chicago"), sides, extra);
    }

    private static String startIn(String timeZone) {
        return "{ date: \"2026-06-14\", timeZone: \"%s\" }".formatted(timeZone);
    }

    private static String logGame(String requestId, String sport, String start, String sides, String extra) {
        return """
                mutation {
                  logGame(input: {
                    requestId: "%s"
                    sport: %s
                    start: %s
                    sides: %s
                    visibility: PRIVATE
                    %s
                  }) {
                    __typename
                    ... on LogGameResponse {
                      game {
                        id
                        origin
                        startDay
                        scoreRecorded
                        recording { recordedAt recordedBy { id firstName } }
                      }
                    }
                    ... on InvalidInputError { message field code }
                    ... on InvalidSportConfigError { message }
                    ... on UserNotFoundError { message userId }
                    ... on PlayerNotAddableError { message userIds }
                    ... on RateLimitedError { message retryAfterSeconds }
                  }
                }
                """.formatted(requestId, sport, start, sides, extra);
    }
}
