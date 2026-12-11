package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.service.GuestService;
import com.wilton.playground.core.service.dto.OwnedGuest;
import com.wilton.playground.user.controller.UserController;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.OffsetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserController.class, GuestController.class})
class GuestControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long OWNER_ID = 1L;

    private static final String GUESTS = """
            query($search: String, $first: Int, $after: String) {
              me {
                guests(search: $search, first: $first, after: $after) {
                  edges { cursor gameCount node { id displayName } }
                  pageInfo { hasNextPage endCursor }
                }
              }
            }
            """;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GuestService guestService;

    private PlaygroundPrincipal principal;

    @BeforeEach
    void stubConversion() {
        when(conversionService.convert(any(OwnedGuest.class), eq(GuestParticipantGraphQLDto.class)))
                .thenAnswer(invocation -> {
                    OwnedGuest guest = invocation.getArgument(0);
                    return new GuestParticipantGraphQLDto(
                            guest.id(), guest.displayName(), guest.addedByUserId(), guest.gameCount());
                });
    }

    private void signIn() {
        principal = TestConstants.principal(OWNER_ID);
        setAuthentication(principal);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(OWNER_ID);
        user.setUsername("testuser");
        when(playgroundUserService.getUserStrict(eq(OWNER_ID), any())).thenReturn(user);
    }

    private void stubWindow(Window<OwnedGuest> window) {
        when(guestService.getOwnedGuests(any(), any(), anyInt(), any())).thenReturn(window);
    }

    private static Window<OwnedGuest> emptyWindow() {
        return Window.from(List.of(), ScrollPosition::offset, false);
    }

    private GraphQlTester.Response guests(String search, Integer first, String after) {
        return graphQlTester
                .document(GUESTS)
                .variable("search", search)
                .variable("first", first)
                .variable("after", after)
                .execute();
    }

    private static String cursorOf(String raw) {
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertBadRequest(GraphQlTester.Response response, String message) {
        response.errors().satisfy(errors -> {
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
            assertThat(errors.getFirst().getMessage()).isEqualTo(message);
        });
    }

    @Test
    void guests_defaultFirstIsTen() {
        signIn();
        stubWindow(emptyWindow());

        guests(null, null, null)
                .path("me.guests.edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(guestService)
                .getOwnedGuests(
                        isNull(),
                        argThat(position -> position instanceof KeysetScrollPosition keyset
                                && keyset.isInitial()
                                && keyset.scrollsForward()),
                        eq(10),
                        eq(principal));
    }

    @Test
    void guests_firstZeroOrFiftyOne_badRequest_fixedMessage_noServiceCall() {
        signIn();

        assertBadRequest(guests(null, 0, null), "first must be between 1 and 50.");
        assertBadRequest(guests(null, 51, null), "first must be between 1 and 50.");
        assertBadRequest(guests(null, -1, null), "first must be between 1 and 50.");

        verifyNoInteractions(guestService);
    }

    @Test
    void guests_firstOneAndFifty_reachTheService() {
        signIn();
        stubWindow(emptyWindow());

        guests(null, 1, null).path("me.guests.edges").entityList(Object.class).hasSize(0);
        guests(null, 50, null).path("me.guests.edges").entityList(Object.class).hasSize(0);

        verify(guestService).getOwnedGuests(isNull(), any(), eq(1), eq(principal));
        verify(guestService).getOwnedGuests(isNull(), any(), eq(50), eq(principal));
    }

    @Test
    void guests_searchOverOneHundred_badRequest_messageDoesNotEchoIt() {
        signIn();
        stubWindow(emptyWindow());
        String tooLong = "Q" + "z".repeat(100);
        String hundredEmoji = "😀".repeat(100);

        assertBadRequest(guests(tooLong, null, null), "search must be at most 100 characters.");
        guests("z".repeat(100), null, null)
                .path("me.guests.edges")
                .entityList(Object.class)
                .hasSize(0);
        guests(hundredEmoji, null, null)
                .path("me.guests.edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(guestService).getOwnedGuests(eq("z".repeat(100)), any(), eq(10), eq(principal));
        verify(guestService).getOwnedGuests(eq(hundredEmoji), any(), eq(10), eq(principal));
    }

    @Test
    void guests_searchWithANul_badRequest_noServiceCall() {
        signIn();

        assertBadRequest(guests("a\u0000", null, null), "search must not contain a NUL character.");

        verifyNoInteractions(guestService);
    }

    @Test
    void guests_afterNotBase64_classificationPinned() {
        signIn();
        String notBase64 = "not*base64!";

        guests(null, null, notBase64).errors().satisfy(errors -> {
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
            assertThat(errors.getFirst().getMessage()).isEqualTo("Invalid cursor.");
        });

        verifyNoInteractions(guestService);
    }

    @Test
    void guests_afterWithBrokenKeysetJson_badRequest_fixedMessage_nothingEchoed() {
        signIn();
        String marker = "zqxmarker";
        GraphQlTester.Response response = guests(null, null, cursorOf("K_{\"name\":\"" + marker + "\","));

        response.errors().satisfy(errors -> {
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
            assertThat(errors.getFirst().getMessage()).isEqualTo("Invalid cursor.");
        });
        assertThat(String.valueOf(response.returnResponse().toMap())).doesNotContain(marker);

        verifyNoInteractions(guestService);
    }

    @Test
    void guests_offsetCursor_badRequest() {
        signIn();
        when(guestService.getOwnedGuests(any(), any(OffsetScrollPosition.class), anyInt(), any()))
                .thenThrow(new IllegalArgumentException("Invalid cursor."));

        assertBadRequest(guests(null, null, cursorOf("O_5")), "Invalid cursor.");

        verify(guestService).getOwnedGuests(isNull(), any(OffsetScrollPosition.class), eq(10), eq(principal));
    }

    @Test
    void guests_edgesCarryGameCount_cursor_andNode() {
        signIn();
        ScrollPosition samPosition = ScrollPosition.forward(Map.of("name", "sam", "id", 7L));
        stubWindow(Window.from(List.of(new OwnedGuest(7L, "Sam", OWNER_ID, 3)), index -> samPosition, false));

        GraphQlTester.Response response = guests(null, null, null);

        response.path("me.guests.edges[0].gameCount")
                .entity(Integer.class)
                .isEqualTo(3)
                .path("me.guests.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("7")
                .path("me.guests.edges[0].node.displayName")
                .entity(String.class)
                .isEqualTo("Sam");
        String cursor =
                response.path("me.guests.edges[0].cursor").entity(String.class).get();
        assertThat(cursor).isNotBlank();
        response.path("me.guests.pageInfo.endCursor").entity(String.class).isEqualTo(cursor);
    }

    @Test
    void guests_cursorRoundTrip_reachesTheServiceAsTheSameNameAndId() {
        signIn();
        ScrollPosition samPosition = ScrollPosition.forward(Map.of("name", "sam", "id", 7L));
        stubWindow(Window.from(List.of(new OwnedGuest(7L, "Sam", OWNER_ID, 3)), index -> samPosition, true));
        String cursor = guests(null, null, null)
                .path("me.guests.pageInfo.endCursor")
                .entity(String.class)
                .get();

        guests(null, null, cursor)
                .path("me.guests.edges")
                .entityList(Object.class)
                .hasSize(1);

        ArgumentCaptor<ScrollPosition> positions = ArgumentCaptor.forClass(ScrollPosition.class);
        verify(guestService, times(2)).getOwnedGuests(isNull(), positions.capture(), eq(10), eq(principal));
        KeysetScrollPosition after =
                (KeysetScrollPosition) positions.getAllValues().get(1);
        assertThat(after.scrollsForward()).isTrue();
        assertThat(after.getKeys()).containsOnlyKeys("name", "id").containsEntry("name", "sam");
        assertThat(after.getKeys().get("id")).isInstanceOf(Long.class).isEqualTo(7L);
    }

    @Test
    void guests_hasNextPage_fromTheWindow() {
        signIn();
        ScrollPosition samPosition = ScrollPosition.forward(Map.of("name", "sam", "id", 7L));
        stubWindow(Window.from(List.of(new OwnedGuest(7L, "Sam", OWNER_ID, 1)), index -> samPosition, true));

        guests(null, null, null)
                .path("me.guests.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void guests_signedOut_refusedAtMe_noServiceCall() {
        guests(null, null, null)
                .errors()
                .satisfy(errors -> {
                    assertThat(errors).hasSize(1);
                    assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.UNAUTHORIZED);
                    assertThat(errors.getFirst().getPath()).isEqualTo("me");
                })
                .path("me")
                .pathDoesNotExist();

        verifyNoInteractions(guestService);
    }
}
