package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class GameInvitationTransitionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller owner;
    private Caller invitee;
    private String gameId;
    private Long invitationId;

    @BeforeEach
    void setUp() {
        owner = caller("transition-race-owner");
        invitee = caller("transition-race-invitee");
        gameId = createPublicBasketballGameAndGetId(owner.tester());
        assertThat(invite()).isEqualTo("SendGameInvitationResponse");
        invitationId = jdbc.queryForObject("SELECT id FROM game_invitation", Long.class);
    }

    static Stream<Arguments> everyPair() {
        return Arrays.stream(Transition.values())
                .flatMap(first -> Arrays.stream(Transition.values()).map(second -> Arguments.of(first, second)));
    }

    @ParameterizedTest(name = "{0} then {1}")
    @MethodSource("everyPair")
    void twoTransitionsAtOnce_onlyTheFirstCounts(Transition first, Transition second) throws Exception {
        long before = gameRevision(owner.tester(), gameId);

        List<String> answers = behindTheInvitation(() -> run(first), () -> run(second));

        assertThat(answers).containsExactly(first.success, first.answerToALaterCall);
        assertThat(jdbc.queryForList("SELECT status FROM game_invitation", String.class))
                .isEqualTo(first.statusesLeft);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + 1);
    }

    @ParameterizedTest
    @EnumSource
    void aTransitionThatWaitsForAReinvite_answersTheNewInvitation(Transition transition) throws Exception {
        jdbc.update("UPDATE game_invitation SET status = 'CANCELLED' WHERE id = ?", invitationId);
        long before = gameRevision(owner.tester(), gameId);

        List<String> answers = behindTheInvitation(this::invite, () -> run(transition));

        assertThat(answers).containsExactly("SendGameInvitationResponse", transition.success);
        assertThat(jdbc.queryForList("SELECT status FROM game_invitation", String.class))
                .isEqualTo(transition.statusesLeft);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + 2);
    }

    private List<String> behindTheInvitation(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "game invitation",
                () -> jdbc.queryForObject(
                        "SELECT id FROM game_invitation WHERE id = ? FOR UPDATE", Long.class, invitationId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String invite() {
        return typename(owner, "sendGameInvitation(input: { gameId: %s, userId: %d })".formatted(gameId, invitee.id()));
    }

    private String run(Transition transition) {
        return typename(transition == Transition.CANCEL ? owner : invitee, transition.call.formatted(invitationId));
    }

    private Caller caller(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }

    private enum Transition {
        ACCEPT(
                "acceptGameInvitation(input: { invitationId: %d })",
                "AcceptGameInvitationResponse", "InvalidInvitationStatusError", List.of("ACCEPTED")),
        DECLINE(
                "declineGameInvitation(input: { invitationId: %d })",
                "DeclineGameInvitationResponse", "InvitationNotFoundError", List.of()),
        CANCEL(
                "cancelGameInvitation(input: { invitationId: %d })",
                "CancelGameInvitationResponse", "InvalidInvitationStatusError", List.of("CANCELLED"));

        private final String call;
        private final String success;
        private final String answerToALaterCall;
        private final List<String> statusesLeft;

        Transition(String call, String success, String answerToALaterCall, List<String> statusesLeft) {
            this.call = call;
            this.success = success;
            this.answerToALaterCall = answerToALaterCall;
            this.statusesLeft = statusesLeft;
        }
    }
}
