package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RosterRulesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String CREATE =
            "addGameParticipant(input: { teamInstance: { requestId: \"$request\", gameId: $game, name: \"New\", userIds: [$users] } })";
    private static final String CREATE_MANY =
            "addGameParticipants(input: { teamInstances: { gameId: $game, teamInstances: [{ name: \"New\", userIds: [$users] }] } })";
    private static final String UPDATE =
            "updateGameParticipant(input: { teamInstance: { id: $away, name: \"Renamed\", userIds: [$users] } })";
    private static final String UPDATE_MANY =
            "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: $home, name: \"Renamed\" }, { id: $away, userIds: [$users] }] } })";
    private static final String ADD_USER = "addUserToTeamInstance(input: { teamInstanceId: $away, userId: $users })";
    private static final String ADD_USERS =
            "addUsersToTeamInstance(input: { teamInstanceId: $away, userIds: [$users] })";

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
            assertThat(placesOf(owner, addManySingles(gameId, player))).containsExactly(place);

            assertThat(saved()).isEqualTo(before);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void planned_hiddenFromTheOwnerSince_addedAgainByTheOwner_isRefusedLikeAMissingPerson(boolean ownerBlocks) {
            String gameId = plannedGame("SINGLES");
            placeOf(player, addSingles(gameId, player));
            blockBetweenOwnerAndPlayer(ownerBlocks);

            assertRefusedLikeAMissingPerson(player, account -> addSingles(gameId, account));
            assertRefusedLikeAMissingPerson(player, account -> addManySingles(gameId, account, other));
        }

        @Test
        void planned_batch_addsOnlyTheMissingPerson() {
            String gameId = plannedGame("SINGLES");
            String place = placeOf(player, addSingles(gameId, player));

            assertThat(placesOf(owner, addManySingles(gameId, player, other)))
                    .hasSize(2)
                    .contains(place);

            assertThat(singlesPlayers(gameId)).containsExactlyInAnyOrder(player.id(), other.id());
        }

        @Test
        void recorded_addedAgain_returnsTheirPlace_andSavesNothing() {
            String gameId = logTennisSingles(owner, me(), player(other), false);
            List<Map<String, Object>> before = saved();

            String place = placeOf(owner, addSingles(gameId, owner));

            assertThat(placeOf(owner, addSingles(gameId, owner))).isEqualTo(place);
            assertThat(placesOf(owner, addManySingles(gameId, owner, other)))
                    .hasSize(2)
                    .contains(place);
            assertThat(saved()).isEqualTo(before);
        }

        @Test
        void recorded_batch_addsOnlyTheMissingPerson_andTellsOnlyThem() {
            String gameId = logTennisSingles(owner, me(), guest("Dave"), false);
            jdbcTemplate.update(
                    "DELETE FROM individual_participant WHERE game_id = ? AND user_id IS NULL", Long.parseLong(gameId));

            assertThat(placesOf(owner, addManySingles(gameId, owner, other))).hasSize(2);

            assertThat(singlesPlayers(gameId)).containsExactlyInAnyOrder(owner.id(), other.id());
            awaitEventPublicationsDrained();
            assertThat(jdbcTemplate.queryForList("SELECT user_id FROM notification", Long.class))
                    .containsExactly(other.id());
        }

        private String addSingles(String gameId, Account account) {
            return "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                    .formatted(gameId, account.id());
        }

        private String addManySingles(String gameId, Account... accounts) {
            return "addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } })"
                    .formatted(gameId, ids(accounts));
        }

        private String placeOf(Account caller, String call) {
            Map<String, Object> added = mutation(
                    caller,
                    call,
                    "... on AddGameParticipantResponse { participant { ... on IndividualParticipant { id } } }");
            assertThat(added).containsEntry("__typename", "AddGameParticipantResponse");
            return (String) map(added.get("participant")).get("id");
        }

        private List<String> placesOf(Account caller, String call) {
            Map<String, Object> added = mutation(
                    caller,
                    call,
                    "... on AddGameParticipantsResponse { participants { ... on IndividualParticipant { id } } }");
            assertThat(added).containsEntry("__typename", "AddGameParticipantsResponse");
            return ((List<?>) added.get("participants"))
                    .stream().map(place -> (String) map(place).get("id")).toList();
        }

        private List<Long> singlesPlayers(String gameId) {
            return jdbcTemplate.queryForList(
                    "SELECT user_id FROM individual_participant WHERE game_id = ?", Long.class, Long.parseLong(gameId));
        }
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
        @ValueSource(strings = {CREATE, CREATE_MANY, UPDATE, UPDATE_MANY, ADD_USER, ADD_USERS})
        void onePersonOnBothTeams_isInput_andNothingIsSaved(String call) {
            assertNothingSaved("InputError", owner, teams.in(call, player));
        }

        @ParameterizedTest
        @ValueSource(strings = {ADD_USER, ADD_USERS})
        void joiningTheOtherTeamToo_isInput_andNothingIsSaved(String call) {
            assertNothingSaved("InputError", player, teams.in(call, player));
        }

        @Test
        void onePersonOnBothTeamsOfOneBatch_isInput_andNothingIsSaved() {
            assertNothingSaved("InputError", owner, bothRosters("$users", "$users", other));
            assertNothingSaved(
                    "InputError",
                    owner,
                    teams.in(
                            "addGameParticipants(input: { teamInstances: { gameId: $game, teamInstances: [{ name: \"C\", userIds: [$users] }, { name: \"D\", userIds: [$users] }] } })",
                            other));
        }

        @ParameterizedTest
        @ValueSource(strings = {CREATE, CREATE_MANY, UPDATE, UPDATE_MANY})
        void aRosterLargerThanTheTeamSize_isInput_andNothingIsSaved(String call) {
            Account third = account("roster-rules-third");

            assertNothingSaved("InputError", owner, teams.in(call, owner, other, third));
        }

        @ParameterizedTest
        @ValueSource(strings = {ADD_USER, ADD_USERS})
        void aFullTeam_isStillRefused(String call) {
            Account late = account("roster-rules-late");
            assertThat(mutationTypename(owner, teams.in(ADD_USERS, owner, other)))
                    .isEqualTo("AddUsersToTeamInstanceResponse");

            assertNothingSaved("RefusedError", owner, teams.in(call, late));
            assertNothingSaved("RefusedError", late, teams.in(call, late));
        }

        @Test
        void swappingTwoPeopleInOneBatch_works() {
            assertThat(mutationTypename(owner, teams.in(ADD_USER, other))).isEqualTo("AddUserToTeamInstanceResponse");

            assertThat(mutationTypename(
                            owner,
                            bothRosters(other.id().toString(), player.id().toString())))
                    .isEqualTo("UpdateGameParticipantsResponse");

            assertThat(rosterOf(teams.home())).containsExactly(other.id());
            assertThat(rosterOf(teams.away())).containsExactly(player.id());
        }

        @Test
        void aRosterThatIsAlreadyTooLarge_canLosePeople() {
            Account third = account("roster-rules-third");
            Account fourth = account("roster-rules-fourth");
            for (Account account : List.of(owner, other, third, fourth)) {
                jdbcTemplate.update(
                        "INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (?, ?)",
                        Long.parseLong(teams.away()),
                        account.id());
            }

            assertThat(mutationTypename(owner, teams.in(UPDATE, owner, other, third)))
                    .isEqualTo("UpdateGameParticipantResponse");

            assertThat(rosterOf(teams.away())).containsExactlyInAnyOrder(owner.id(), other.id(), third.id());
        }

        @Test
        void aGuestTakesNoPlace() {
            assertThat(mutationTypename(
                            owner,
                            teams.in(
                                    "addGuestToTeamInstance(input: { teamInstanceId: $away, displayName: \"Dave\" })")))
                    .isEqualTo("AddGuestToTeamInstanceResponse");

            assertThat(mutationTypename(owner, teams.in(UPDATE, owner, other)))
                    .isEqualTo("UpdateGameParticipantResponse");

            assertThat(rosterOf(teams.away())).containsExactlyInAnyOrder(owner.id(), other.id());
        }

        @Test
        void aBlockedPersonAndAMissingOne_nextToSomeoneOnTheOtherTeam_getTheSameAnswer() {
            block(other, owner);

            assertRefusedLikeAMissingPerson(other, account -> teams.in(ADD_USERS, player, account));
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void someoneHiddenFromTheOwner_alreadyOnThatTeam_isRefusedLikeAMissingPerson(boolean ownerBlocks) {
            blockBetweenOwnerAndPlayer(ownerBlocks);

            assertRefusedLikeAMissingPerson(player, account -> teams.in(ADD_USER.replace("$away", "$home"), account));
            assertRefusedLikeAMissingPerson(player, account -> teams.in(ADD_USERS.replace("$away", "$home"), account));
        }

        @ParameterizedTest
        @ValueSource(strings = {ADD_USER, ADD_USERS})
        void someoneHiddenFromTheOwner_onTheOtherTeam_isRefusedLikeAMissingPerson(String call) {
            block(player, owner);

            assertRefusedLikeAMissingPerson(player, account -> teams.in(call, account));
        }

        @Test
        void onePersonAddedToBothTeamsAtOnce_endsUpOnOne() throws Exception {
            List<String> answers = atOnce(
                    () -> mutationTypename(owner, teams.in(ADD_USER.replace("$away", "$home"), other)),
                    () -> mutationTypename(other, teams.in(ADD_USER, other)));

            assertThat(answers).containsExactlyInAnyOrder("AddUserToTeamInstanceResponse", "InputError");
            assertThat(jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM team_instance_members WHERE user_id = ?", Long.class, other.id()))
                    .isOne();
        }

        @Test
        void twoPeopleAtOnceForTheLastPlace_oneGetsIt_theOtherIsRefused() throws Exception {
            Account late = account("roster-rules-late");
            assertThat(mutationTypename(owner, teams.in(ADD_USER, owner))).isEqualTo("AddUserToTeamInstanceResponse");

            List<String> answers = atOnce(
                    () -> mutationTypename(other, teams.in(ADD_USER, other)),
                    () -> mutationTypename(late, teams.in(ADD_USER, late)));

            assertThat(answers).containsExactlyInAnyOrder("AddUserToTeamInstanceResponse", "RefusedError");
            assertThat(rosterOf(teams.away())).hasSize(2).contains(owner.id());
        }

        private List<String> atOnce(Callable<String> one, Callable<String> two) throws Exception {
            CountDownLatch start = new CountDownLatch(1);
            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                Future<String> first = pool.submit(() -> {
                    start.await();
                    return one.call();
                });
                Future<String> second = pool.submit(() -> {
                    start.await();
                    return two.call();
                });
                start.countDown();
                return List.of(
                        first.get(WAITER_SECONDS, TimeUnit.SECONDS), second.get(WAITER_SECONDS, TimeUnit.SECONDS));
            }
        }

        private String bothRosters(String home, String away, Account... accounts) {
            return teams.in(
                    "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: $home, userIds: [%s] }, { id: $away, userIds: [%s] }] } })"
                            .formatted(home, away),
                    accounts);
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
        void aRosterThatIsTooLargeWithItsGuest_isInput_andNothingIsSaved() {
            assertNothingSaved("InputError", owner, teams.in(UPDATE, owner, other));
        }

        @ParameterizedTest
        @ValueSource(strings = {ADD_USER, ADD_USERS})
        void aTeamThatIsFullWithItsGuest_isRefused(String call) {
            assertNothingSaved("RefusedError", owner, teams.in(call, other));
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

    private void assertNothingSaved(String answer, Account caller, String call) {
        List<Map<String, Object>> before = saved();
        assertThat(mutationTypename(caller, call)).isEqualTo(answer);
        assertThat(saved()).isEqualTo(before);
    }

    private String plannedGame(String format) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { tennis: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: { format: %s }, visibility: PUBLIC } })"
                        .formatted(UUID.randomUUID(), format),
                "... on CreateGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }

    private String addTeam(String gameId, String name) {
        Map<String, Object> added = mutation(
                owner,
                "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"%s\" } })"
                        .formatted(UUID.randomUUID(), gameId, name),
                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }");
        assertThat(added).containsEntry("__typename", "AddGameParticipantResponse");
        return (String) map(added.get("participant")).get("id");
    }

    private List<Map<String, Object>> saved() {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForList("""
                SELECT 'team' AS kind, t.id, t.name, m.user_id FROM team_instance t
                LEFT JOIN team_instance_members m ON m.team_instance_id = t.id
                UNION ALL
                SELECT 'single', i.id, NULL, i.user_id FROM individual_participant i
                UNION ALL
                SELECT 'revision', r.game_id, NULL, r.revision FROM game_revision r
                UNION ALL
                SELECT 'notification', count(*), NULL, NULL FROM notification
                ORDER BY 1, 2, 4
                """);
    }
}
