package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addAthlete;
import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.guestUsedBefore;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class EmptySinglesPlaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String OWNER_SUB = "empty-place-owner";
    private static final String MISSING = "999999999";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account owner;
    private Account leaver;
    private Account rival;
    private Account other;
    private String gameId;
    private Long empty;
    private Long taken;
    private Kept before;

    @BeforeEach
    void theWinnerLeavesAPlayedGame() {
        owner = account(OWNER_SUB);
        leaver = account("empty-place-leaver");
        rival = account("empty-place-rival");
        other = account("empty-place-other");
        gameId = logTennisSingles(owner, player(leaver), player(rival), true);
        empty = sidesOf(gameId).first();
        taken = sidesOf(gameId).second();
        saveOwnStats(leaver, StatsMutation.TENNIS, gameId, "aces: 3");
        before = kept();
        assertThat(before.winner()).isEqualTo(empty.toString());
        assertThat(mutationTypename(leaver, removeUserCall(empty, leaver))).isEqualTo(ATHLETES_REMOVED);
    }

    @Test
    void anAccount_takesThePlaceWithItsScore_butWithoutTheNumbersOfWhoLeft() {
        fill(owner, addToTeam(gameId, empty, other.id()));

        assertThat(accountsInOrder()).containsExactly(other.id(), rival.id());
        assertThat(kept()).isEqualTo(before);
        assertThat(rosters.statsIn("tennis_stats", gameId)).isEmpty();
        awaitNotificationCount(other.tester(), 1);
    }

    @Test
    void aTypedName_andLaterTheSameOneAgain_takeThePlace() {
        fill(owner, addGuestToTeam(gameId, empty, "Dave"));
        assertThat(rosters.guestNamesOnTeam(empty)).containsExactly("Dave");
        assertThat(kept()).isEqualTo(before);

        String another = logTennisSingles(owner, player(leaver), player(rival), true);
        Long emptyThere = sidesOf(another).first();
        assertThat(mutationTypename(leaver, removeUserCall(emptyThere, leaver))).isEqualTo(ATHLETES_REMOVED);
        fill(owner, addAthlete(UUID.randomUUID(), another, emptyThere, guestUsedBefore(rosters.guestNamed("Dave"))));
        assertThat(rosters.guestNamesOnTeam(emptyThere)).containsExactly("Dave");
    }

    @Test
    void whoRunsTheGame_takesThePlaceThemselves_andAgainAfterLeavingIt() {
        fill(owner, addToTeam(gameId, empty, owner.id()));
        assertThat(mutationTypename(owner, removeUserCall(empty, owner))).isEqualTo(ATHLETES_REMOVED);

        fill(owner, addToTeam(gameId, empty, owner.id()));

        assertThat(accountsInOrder()).containsExactly(owner.id(), rival.id());
        assertThat(kept()).isEqualTo(before);
    }

    @Test
    void whoLeft_isPutBackByNobody_andAPlayerPutsNobodyIn() {
        assertRefused(owner, addToTeam(gameId, empty, leaver.id()));
        assertRefused(leaver, addToTeam(gameId, empty, leaver.id()));
        assertRefused(rival, addToTeam(gameId, empty, other.id()));
        assertRefused(rival, addGuestToTeam(gameId, empty, "Dave"));
        assertRefused(rival, addToTeam(gameId, empty, rival.id()));

        assertThat(accountsInOrder()).containsExactly(null, rival.id());
    }

    @Test
    void onlyTheEmptyPlaceOfThisGame_takesSomebody() {
        String another = logTennisSingles(owner, player(leaver), player(rival), true);
        Long emptyThere = sidesOf(another).first();
        assertThat(mutationTypename(leaver, removeUserCall(emptyThere, leaver))).isEqualTo(ATHLETES_REMOVED);

        assertRefused(owner, addToTeam(gameId, taken, other.id()));
        assertRefused(owner, addGuestToSingles(gameId, "Dave"));
        assertThat(refusalWithoutReference(owner, addToTeam(gameId, emptyThere, other.id())))
                .containsEntry("__typename", "RefusedError")
                .isEqualTo(refusalWithoutReference(owner, addToTeam(gameId, MISSING, other.id())));

        assertThat(accountsInOrder()).containsExactly(null, rival.id());
        assertThat(rosters.singlesSideHasNoAthlete(emptyThere)).isTrue();
    }

    @Test
    void twoPeopleFillThePlaceAtOnce_theFirstIsIn() throws Exception {
        try (GameRowLockGate gate =
                new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            assertThat(gate.runInQueueOrder(
                            () -> mutationTypename(owner, addToTeam(gameId, empty, other.id())),
                            () -> mutationTypename(owner, addGuestToTeam(gameId, empty, "Dave"))))
                    .containsExactly(ATHLETE_ADDED, "RefusedError");
        }

        assertThat(rosters.placesOn(empty)).hasSize(1);
        assertThat(accountsInOrder()).containsExactly(other.id(), rival.id());
    }

    @Test
    void whoWatchesTheGame_isToldOnce() {
        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester(OWNER_SUB),
                gameId,
                "... on GameChangedEvent { game { description sides { athletes { person { name } } } } }")) {
            fill(owner, addGuestToTeam(gameId, empty, "Dave"));
            assertThat(mutationTypename(
                            owner, "updateGame(input: { id: %s, description: \"Windy\" })".formatted(gameId)))
                    .isEqualTo("UpdateGameResponse");

            Map<String, Object> filled = map(feed.next().get("game"));
            assertThat(filled.get("description")).isNull();
            assertThat(guestNameOnFirstSide(filled)).isEqualTo("Dave");
            assertThat(map(feed.next().get("game"))).containsEntry("description", "Windy");
        }
    }

    private static Object guestNameOnFirstSide(Map<String, Object> game) {
        Map<String, Object> athlete =
                listOf(listOf(game.get("sides")).getFirst().get("athletes")).getFirst();
        return map(athlete.get("person")).get("name");
    }

    private static void fill(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo(ATHLETE_ADDED);
    }

    private List<Long> accountsInOrder() {
        return rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId));
    }

    private Kept kept() {
        String winner = owner.tester()
                .document("query { game(id: %s) { winnerSide { id } } }".formatted(gameId))
                .execute()
                .path("game.winnerSide.id")
                .entity(String.class)
                .get();
        return new Kept(
                rosters.sidesOf(Long.valueOf(gameId)),
                rosters.tennisSetsOfSinglesSide(empty),
                rosters.tennisSetsOfSinglesSide(taken),
                winner);
    }

    private record Kept(
            List<Long> sides,
            List<Map<String, Object>> firstScore,
            List<Map<String, Object>> secondScore,
            String winner) {}
}
