package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class GameInvitationSendRaceIntegrationTest extends AbstractIntegrationTest {

    private static final int INVITEES = 6;
    private static final int ROUNDS = 15;
    private static final String INVITED_USERS = "SELECT p.user_id FROM game_athlete ga"
            + " JOIN person p ON p.id = ga.person_id WHERE ga.invited_by_id IS NOT NULL";

    @Autowired
    private GameInvitationService gameInvitationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller owner;
    private Caller editor;
    private List<Long> inviteeIds;
    private Long gameId;

    @BeforeEach
    void setUp() {
        owner = caller("send-race-owner");
        editor = caller("send-race-editor");
        inviteeIds = new ArrayList<>();
        for (int i = 0; i < INVITEES; i++) {
            inviteeIds.add(caller("send-race-invitee-" + i).id());
        }
        gameId = Long.valueOf(createPublicBasketballGameAndGetId(owner.tester()));
        assertThat(typename(owner, "addGameEditor(input: { gameId: %d, userId: %d })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
    }

    @Test
    void twoManagersInvitingTheSamePeopleInOppositeOrders_neitherFails_andEachPersonIsInvitedAndToldOnce()
            throws Exception {
        List<String> failures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                jdbc.update("DELETE FROM game_athlete");
                jdbc.update("DELETE FROM notification");
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<List<Long>>> calls = List.of(
                        pool.submit(() -> sendTogether(together, owner, inviteeIds)),
                        pool.submit(() -> sendTogether(together, editor, inviteeIds.reversed())));
                List<List<Long>> notInvited = new ArrayList<>();
                for (Future<List<Long>> call : calls) {
                    try {
                        notInvited.add(call.get(30, TimeUnit.SECONDS));
                    } catch (ExecutionException e) {
                        failures.add(NestedExceptionUtils.getMostSpecificCause(e)
                                .getClass()
                                .getSimpleName());
                    }
                }
                assertThat(notInvited).allSatisfy(ids -> assertThat(ids).isEmpty());
                assertThat(jdbc.queryForList(INVITED_USERS, Long.class))
                        .containsExactlyInAnyOrderElementsOf(inviteeIds);
                awaitEventPublicationsDrained();
                assertThat(jdbc.queryForList("SELECT user_id FROM notification", Long.class))
                        .containsExactlyInAnyOrderElementsOf(inviteeIds);
            }
        }
        assertThat(failures).as("failed calls of " + 2 * ROUNDS).isEmpty();
    }

    @Test
    void aPlaceTheDatabaseRefuses_failsTheWholeCall_andNobodyIsInvited() throws Exception {
        Long refused = inviteeIds.get(1);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbc,
                        "place",
                        () -> jdbc.update(
                                "INSERT INTO game_athlete (game_id, person_id, invited_by_id)"
                                        + " SELECT ?, id, ? FROM person WHERE user_id = ?",
                                gameId,
                                editor.id(),
                                refused))) {
            gate.hold();
            Future<?> call =
                    pool.submit(() -> gameInvitationService.sendInvitations(gameId, inviteeIds, principal(owner)));
            gate.awaitWaiterOn("insert into game_athlete");
            gate.release();

            assertThatThrownBy(() -> call.get(WAITER_SECONDS, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(jdbc.queryForList(INVITED_USERS, Long.class)).containsExactly(refused);
    }

    private List<Long> sendTogether(CyclicBarrier together, Caller manager, List<Long> userIds) throws Exception {
        together.await(30, TimeUnit.SECONDS);
        return gameInvitationService.sendInvitations(gameId, userIds, principal(manager));
    }

    private Caller caller(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }
}
