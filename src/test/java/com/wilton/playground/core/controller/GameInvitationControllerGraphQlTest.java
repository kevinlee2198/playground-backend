package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GameInvitationService;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameInvitationController.class)
class GameInvitationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameInvitationService gameInvitationService;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @BeforeEach
    void signIn() {
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
    }

    @Test
    void sendGameInvitations_100People_isNotRefusedByValidation() {
        when(gameInvitationService.sendInvitations(eq(7L), anyList(), eq(principal)))
                .thenReturn(List.of(100L));

        graphQlTester
                .document(
                        "mutation { " + sendToPeople(100) + " { ... on SendGameInvitationsResponse { notInvited } } }")
                .execute()
                .path("sendGameInvitations.notInvited")
                .entityList(String.class)
                .containsExactly("100");
        verify(gameInvitationService).sendInvitations(eq(7L), argThat(ids -> ids.size() == 100), eq(principal));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    void sendGameInvitations_noneOrMoreThan100People_isTopLevelBadRequest(int people) {
        isABadRequest("sendGameInvitations", sendToPeople(people));
    }

    @Test
    void withdrawGameInvitations_moreThan100Athletes_isTopLevelBadRequest() {
        isABadRequest(
                "withdrawGameInvitations",
                "withdrawGameInvitations(input: { gameId: 7, athleteIds: [%s] })".formatted(ids(101)));
    }

    private void isABadRequest(String field, String mutation) {
        graphQlTester
                .document("mutation { " + mutation + " { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path(field)
                .pathDoesNotExist();
        verifyNoInteractions(gameInvitationService);
    }

    private static String sendToPeople(int count) {
        return "sendGameInvitations(input: { gameId: 7, userIds: [%s] })".formatted(ids(count));
    }

    private static String ids(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(Integer::toString).collect(Collectors.joining(", "));
    }
}
