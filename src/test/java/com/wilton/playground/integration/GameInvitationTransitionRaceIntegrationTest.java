package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static com.wilton.playground.integration.RosterMutations.withdrawInvitations;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class GameInvitationTransitionRaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REFUSED = "RefusedError";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account owner;
    private Account invitee;
    private String gameId;
    private Long placeId;

    @BeforeEach
    void setUp() {
        owner = account("transition-race-owner");
        invitee = account("transition-race-invitee");
        gameId = comingGame(owner, BASKETBALL, "PRIVATE", Duration.ofDays(7), null);
        assertThat(mutationTypename(
                        owner,
                        "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invitee.id())))
                .isEqualTo("SendGameInvitationsResponse");
        placeId = rosters.placeOf(gameId, invitee.id());
    }

    static Stream<Arguments> everyPair() {
        return Stream.of(
                Arguments.of(Step.IN, Step.IN, Step.IN.success, List.of("IN"), 1),
                Arguments.of(Step.IN, Step.CANNOT, Step.CANNOT.success, List.of("OUT"), 2),
                Arguments.of(Step.IN, Step.WITHDRAW, REFUSED, List.of("IN"), 1),
                Arguments.of(Step.CANNOT, Step.IN, Step.IN.success, List.of("IN"), 2),
                Arguments.of(Step.CANNOT, Step.CANNOT, Step.CANNOT.success, List.of("OUT"), 1),
                Arguments.of(Step.CANNOT, Step.WITHDRAW, Step.WITHDRAW.success, List.of(), 2),
                Arguments.of(Step.WITHDRAW, Step.IN, REFUSED, List.of(), 1),
                Arguments.of(Step.WITHDRAW, Step.CANNOT, REFUSED, List.of(), 1),
                Arguments.of(Step.WITHDRAW, Step.WITHDRAW, Step.WITHDRAW.success, List.of(), 1));
    }

    @ParameterizedTest(name = "{0} then {1}")
    @MethodSource("everyPair")
    void anAnswerAndAWithdrawalAtOnce_theSecondMeetsWhatTheFirstLeft(
            Step first, Step second, String secondIsTold, List<String> answersLeft, int changes) throws Exception {
        long before = gameRevision(owner.tester(), gameId);

        List<String> told;
        try (GameRowLockGate gate =
                new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            told = gate.runInQueueOrder(() -> run(first), () -> run(second));
        }

        assertThat(told).containsExactly(first.success, secondIsTold);
        assertThat(jdbcTemplate.queryForList(
                        "SELECT answer FROM game_athlete WHERE game_id = ?", String.class, Long.valueOf(gameId)))
                .isEqualTo(answersLeft);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + changes);
    }

    private String run(Step step) {
        return switch (step) {
            case IN -> mutationTypename(invitee, sayIn(gameId));
            case CANNOT -> mutationTypename(invitee, sayCannot(gameId));
            case WITHDRAW -> mutationTypename(owner, withdrawInvitations(gameId, placeId));
        };
    }

    private enum Step {
        IN(RosterMutations.ANSWERED),
        CANNOT(RosterMutations.ANSWERED),
        WITHDRAW("WithdrawGameInvitationsResponse");

        private final String success;

        Step(String success) {
            this.success = success;
        }
    }
}
