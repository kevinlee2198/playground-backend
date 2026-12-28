package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class RosterRulesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String CREATE =
            "addGameParticipant(input: { teamInstance: { requestId: \"$request\", gameId: $game, name: \"New\", userIds: [$users] } })";
    private static final String ADD_USER = "addUserToTeamInstance(input: { teamInstanceId: $away, userId: $users })";
    private static final String ADD_TO_HOME = "addUserToTeamInstance(input: { teamInstanceId: $home, userId: $users })";
    private static final String REMOVE_FROM_HOME =
            "removeUserFromTeamInstance(input: { teamInstanceId: $home, userId: $users })";
    private static final String CANCEL = "cancelGame(input: { gameId: $game })";
    private static final String FINALIZE = "finalizeGameResults(input: { id: %s })";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;
    private Account player;
    private Account other;

    @BeforeEach
    void provisionAccounts() {
        owner = account("roster-rules-owner");
        player = account("roster-rules-player");
        other = account("roster-rules-other");
    }

    @Nested
    class SomeoneAlreadyInASinglesGame {

        @Test
        void planned_addedAgain_returnsTheirPlace_andSavesNothing() {
            String gameId = plannedGame("SINGLES");
            String place = placeOf(player, addSingles(gameId, player));
            List<Map<String, Object>> before = saved();

            assertThat(placeOf(player, addSingles(gameId, player))).isEqualTo(place);
            assertThat(placeOf(owner, addSingles(gameId, player))).isEqualTo(place);

            assertThat(saved()).isEqualTo(before);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void planned_hiddenFromTheOwnerSince_addedAgainByTheOwner_isRefusedLikeAMissingPerson(boolean ownerBlocks) {
            String gameId = plannedGame("SINGLES");
            placeOf(player, addSingles(gameId, player));
            blockBetweenOwnerAndPlayer(ownerBlocks);

            assertRefusedLikeAMissingPerson(player, account -> addSingles(gameId, account));
        }

        @Test
        void recorded_addedAgain_returnsTheirPlace_andSavesNothing() {
            String gameId = logTennisSingles(owner, me(), player(other), false);
            List<Map<String, Object>> before = saved();

            String place = placeOf(owner, addSingles(gameId, owner));

            assertThat(placeOf(owner, addSingles(gameId, owner))).isEqualTo(place);
            assertThat(saved()).isEqualTo(before);
        }

        @Test
        void aJoinWaitsWhileTheOwnerCancels_andIsRefused() throws Exception {
            String gameId = plannedGame("SINGLES");

            List<String> answers = oneAfterTheOtherWaited(
                    gameId,
                    () -> mutationTypename(owner, CANCEL.replace("$game", gameId)),
                    () -> mutationTypename(player, addSingles(gameId, player)));

            assertThat(answers).containsExactly("CancelGameResponse", "RefusedError");
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        }

        @Test
        void leavingWaitsWhileTheOwnerFinalizes_andIsRefused() throws Exception {
            String gameId = plannedGame("SINGLES");
            String place = placeOf(player, addSingles(gameId, player));
            play(gameId);

            List<String> answers = oneAfterTheOtherWaited(
                    gameId,
                    () -> mutationTypename(owner, FINALIZE.formatted(gameId)),
                    () -> mutationTypename(
                            player, "removeGameParticipant(input: { individual: { id: %s } })".formatted(place)));

            assertThat(answers).containsExactly("FinalizeGameResultsResponse", "RefusedError");
        }

        private String addSingles(String gameId, Account account) {
            return "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                    .formatted(gameId, account.id());
        }

        private String placeOf(Account caller, String call) {
            Map<String, Object> added = mutation(
                    caller,
                    call,
                    "... on AddGameParticipantResponse { participant { ... on IndividualParticipant { id } } }");
            assertThat(added).containsEntry("__typename", "AddGameParticipantResponse");
            return (String) map(added.get("participant")).get("id");
        }
    }

    @Test
    void twoOrganizersAddTheSecondTeamAtOnce_theFirstIsAdded_theOtherIsRefused() throws Exception {
        String gameId = plannedGame("DOUBLES");
        addTeam(gameId, "Home");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, other.id())))
                .isEqualTo("AddGameEditorResponse");

        List<String> answers = oneAfterTheOtherWaited(
                gameId,
                () -> mutationTypename(owner, newTeam(gameId, "Away")),
                () -> mutationTypename(other, newTeam(gameId, "Late")));

        assertThat(answers).containsExactly("AddGameParticipantResponse", "RefusedError");
        assertThat(jdbcTemplate.queryForList("SELECT name FROM team_instance ORDER BY id", String.class))
                .containsExactly("Home", "Away");
    }

    @Test
    void theSecondTeamSentAgain_returnsThatTeam() {
        String gameId = plannedGame("DOUBLES");
        addTeam(gameId, "Home");
        String away = newTeam(gameId, "Away");

        assertThat(mutationTypename(owner, away)).isEqualTo("AddGameParticipantResponse");
        assertThat(mutationTypename(owner, away)).isEqualTo("AddGameParticipantResponse");

        assertThat(rosters.teamsOf(Long.valueOf(gameId))).hasSize(2);
    }

    @Nested
    class APlannedTeamGame {

        private Teams teams;

        @BeforeEach
        void doublesWithThePlayerOnTheHomeTeam() {
            String gameId = plannedGame("DOUBLES");
            teams = new Teams(gameId, addTeam(gameId, "Home"), addTeam(gameId, "Away"));
            assertThat(mutationTypename(
                            player,
                            "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                    .formatted(teams.home(), player.id())))
                    .isEqualTo("AddUserToTeamInstanceResponse");
        }

        @ParameterizedTest
        @ValueSource(strings = {CREATE, ADD_USER})
        void onePersonOnBothTeams_isInput_andNothingIsSaved(String call) {
            assertNothingSaved("InputError", owner, teams.in(call, player));
        }

        @Test
        void joiningTheirOwnTeamAgain_works_andNothingIsSaved() {
            assertNothingSaved("AddUserToTeamInstanceResponse", player, teams.in(ADD_TO_HOME, player));
        }

        @Test
        void anOrganizerTakesAPlayerOffACancelledGame() {
            assertThat(mutationTypename(owner, teams.in(CANCEL))).isEqualTo("CancelGameResponse");

            assertThat(mutationTypename(owner, teams.in(REMOVE_FROM_HOME, player)))
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");

            assertThat(rosterOf(teams.home())).isEmpty();
        }

        @Test
        void aRosterLargerThanTheTeamSize_isInput_andNothingIsSaved() {
            Account third = account("roster-rules-third");

            assertNothingSaved("InputError", owner, teams.in(CREATE, owner, other, third));
        }

        @Test
        void aFullTeam_isStillRefused() {
            Account late = account("roster-rules-late");
            fillTheAwayTeam();

            assertNothingSaved("RefusedError", owner, teams.in(ADD_USER, late));
            assertNothingSaved("RefusedError", late, teams.in(ADD_USER, late));
        }

        @Test
        void someoneOnATeamThatIsAlreadyTooLarge_addedAgain_works_andNothingIsSaved() {
            Account third = account("roster-rules-third");
            for (Account account : List.of(owner, other, third)) {
                rosters.putOnTeam(account.id(), Long.valueOf(teams.away()));
            }

            assertNothingSaved("AddUserToTeamInstanceResponse", owner, teams.in(ADD_USER, third));
        }

        @Test
        void aGuestTakesNoPlace() {
            String addGuest =
                    teams.in("addGuestToTeamInstance(input: { teamInstanceId: $away, displayName: \"Dave\" })");
            assertThat(mutationTypename(owner, addGuest)).isEqualTo("AddGuestToTeamInstanceResponse");

            fillTheAwayTeam();
            assertThat(mutationTypename(owner, addGuest)).isEqualTo("AddGuestToTeamInstanceResponse");

            assertThat(rosterOf(teams.away())).containsExactlyInAnyOrder(owner.id(), other.id());
        }

        @Test
        void aBlockedPersonAndAMissingOne_nextToSomeoneOnTheOtherTeam_getTheSameAnswer() {
            block(other, owner);

            assertRefusedLikeAMissingPerson(other, account -> teams.in(CREATE, player, account));
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void someoneHiddenFromTheOwner_alreadyOnThatTeam_isRefusedLikeAMissingPerson(boolean ownerBlocks) {
            blockBetweenOwnerAndPlayer(ownerBlocks);

            assertRefusedLikeAMissingPerson(player, account -> teams.in(ADD_TO_HOME, account));
        }

        @Test
        void someoneHiddenFromTheOwner_onTheOtherTeam_isRefusedLikeAMissingPerson() {
            block(player, owner);

            assertRefusedLikeAMissingPerson(player, account -> teams.in(ADD_USER, account));
        }

        @Test
        void onePersonJoinsBothTeamsAtOnce_theSecondWaitsForTheGame_andIsRefused() throws Exception {
            List<String> answers = oneAfterTheOtherWaited(
                    teams.game(),
                    () -> mutationTypename(other, teams.in(ADD_TO_HOME, other)),
                    () -> mutationTypename(other, teams.in(ADD_USER, other)));

            assertThat(answers).containsExactly("AddUserToTeamInstanceResponse", "RefusedError");
            assertThat(rosterOf(teams.home())).containsExactlyInAnyOrder(player.id(), other.id());
            assertThat(rosterOf(teams.away())).isEmpty();
        }

        @Test
        void aJoinWaitsWhileTheOwnerCancels_andIsRefused() throws Exception {
            List<String> answers = oneAfterTheOtherWaited(
                    teams.game(),
                    () -> mutationTypename(owner, teams.in(CANCEL)),
                    () -> mutationTypename(other, teams.in(ADD_TO_HOME, other)));

            assertThat(answers).containsExactly("CancelGameResponse", "RefusedError");
            assertThat(rosterOf(teams.home())).containsExactly(player.id());
        }

        @Test
        void twoPeopleAtOnceForTheLastPlace_theFirstGetsIt_theOtherIsRefused() throws Exception {
            Account late = account("roster-rules-late");

            List<String> answers = oneAfterTheOtherWaited(
                    teams.game(),
                    () -> mutationTypename(other, teams.in(ADD_TO_HOME, other)),
                    () -> mutationTypename(late, teams.in(ADD_TO_HOME, late)));

            assertThat(answers).containsExactly("AddUserToTeamInstanceResponse", "RefusedError");
            assertThat(rosterOf(teams.home())).containsExactlyInAnyOrder(player.id(), other.id());
        }

        @Test
        void leavingWaitsWhileTheOwnerFinalizes_andIsRefused() throws Exception {
            play(teams.game());

            List<String> answers = oneAfterTheOtherWaited(
                    teams.game(),
                    () -> mutationTypename(owner, FINALIZE.formatted(teams.game())),
                    () -> mutationTypename(player, teams.in(REMOVE_FROM_HOME, player)));

            assertThat(answers).containsExactly("FinalizeGameResultsResponse", "RefusedError");
            assertThat(rosterOf(teams.home())).containsExactly(player.id());
        }

        private void fillTheAwayTeam() {
            for (Account account : List.of(owner, other)) {
                assertThat(mutationTypename(owner, teams.in(ADD_USER, account)))
                        .isEqualTo("AddUserToTeamInstanceResponse");
            }
        }
    }

    @Nested
    class ARecordedDoublesGame {

        private Teams teams;

        @BeforeEach
        void theOwnerAndAGuestAgainstAGuest() {
            String gameId = loggedGameId(logGameRaw(
                    owner,
                    input(
                            "{ tennis: { format: DOUBLES } }",
                            yesterdayInChicago(),
                            side(owner, named("Home", guest("Ann")), null),
                            side(owner, named("Away", me(), guest("Bo")), null),
                            "")));
            LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
            teams = new Teams(gameId, fixtures.teamInstanceId(gameId, "Home"), fixtures.teamInstanceId(gameId, "Away"));
        }

        @Test
        void aTeamThatIsFullWithItsGuest_isRefused() {
            assertNothingSaved("RefusedError", owner, teams.in(ADD_USER, other));
        }
    }

    private record Teams(String game, String home, String away) {

        private String in(String call, Account... accounts) {
            return call.replace("$request", UUID.randomUUID().toString())
                    .replace("$game", game)
                    .replace("$home", home)
                    .replace("$away", away)
                    .replace("$users", ids(accounts));
        }
    }

    private static String ids(Account... accounts) {
        return String.join(
                ", ",
                List.of(accounts).stream()
                        .map(account -> account.id().toString())
                        .toList());
    }

    private void blockBetweenOwnerAndPlayer(boolean ownerBlocks) {
        if (ownerBlocks) {
            block(owner, player);
        } else {
            block(player, owner);
        }
    }

    private void assertRefusedLikeAMissingPerson(Account hidden, Function<Account, String> call) {
        List<Map<String, Object>> before = saved();

        Map<String, Object> refusal = refusalWithoutReference(owner, call.apply(hidden));
        Map<String, Object> missing =
                refusalWithoutReference(owner, call.apply(new Account(hidden.tester(), 999_999_999L)));

        assertThat(refusal).containsEntry("__typename", "RefusedError").isEqualTo(missing);
        assertThat(saved()).isEqualTo(before);
    }

    private void play(String gameId) {
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        assertThat(mutationTypename(owner, "endGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("EndGameResponse");
    }

    private List<String> oneAfterTheOtherWaited(String gameId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(gameId)))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private void assertNothingSaved(String answer, Account caller, String call) {
        List<Map<String, Object>> before = saved();
        assertThat(mutationTypename(caller, call)).isEqualTo(answer);
        assertThat(saved()).isEqualTo(before);
    }

    private String plannedGame(String format) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { requestId: \"%s\", sport: { tennis: { format: %s } }, localStart: \"2026-04-01T18:00\", timeZone: \"UTC\", visibility: PUBLIC })"
                        .formatted(UUID.randomUUID(), format),
                "... on CreateGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }

    private String addTeam(String gameId, String name) {
        Map<String, Object> added = mutation(
                owner,
                newTeam(gameId, name),
                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }");
        assertThat(added).containsEntry("__typename", "AddGameParticipantResponse");
        return (String) map(added.get("participant")).get("id");
    }

    private static String newTeam(String gameId, String name) {
        return "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"%s\" } })"
                .formatted(UUID.randomUUID(), gameId, name);
    }

    private List<Map<String, Object>> saved() {
        awaitEventPublicationsDrained();
        List<Map<String, Object>> saved = new ArrayList<>(rosters.savedSidesPlayersAndScores());
        saved.addAll(jdbcTemplate.queryForList("""
                SELECT 'revision' AS kind, game_id, revision FROM game_revision
                UNION ALL
                SELECT 'notification', count(*), NULL FROM notification
                ORDER BY 1, 2
                """));
        return saved;
    }
}
