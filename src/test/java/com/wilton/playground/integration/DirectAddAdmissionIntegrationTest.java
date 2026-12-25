package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class DirectAddAdmissionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration AT_ONCE = Duration.ofSeconds(5);

    private record Account(HttpGraphQlTester tester, String id) {}

    @Autowired
    private DataSource dataSource;

    private Account owner;
    private Account stranger;
    private Account other;

    @BeforeEach
    void provisionAccounts() {
        owner = account("daa-owner");
        stranger = account("daa-stranger");
        other = account("daa-other");
    }

    @Nested
    class AuthorizeFirst {

        @Test
        void stranger_addUserToTeamInstance_forAnother_whileTheTeamRowIsLocked_isForbiddenAtOnce() throws SQLException {
            String gameId = createBasketballGame();
            String teamId = createTeam(gameId);

            GraphQlTester.Response response;
            Duration elapsed;
            try (Connection holder = dataSource.getConnection()) {
                holder.setAutoCommit(false);
                try {
                    lockRow(holder, "select id from team_instance where id = ? for update", teamId);
                    long start = System.nanoTime();
                    response = stranger.tester()
                            .document("""
                                    mutation {
                                      addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename }
                                    }
                                    """.formatted(teamId, other.id()))
                            .execute();
                    elapsed = Duration.ofNanos(System.nanoTime() - start);
                } finally {
                    holder.rollback();
                }
            }

            assertForbidden(response);
            assertThat(elapsed).isLessThan(AT_ONCE);
        }

        @Test
        void stranger_updateGameParticipant_withUserIds_whileTheGameRowIsLocked_isForbiddenAtOnce()
                throws SQLException {
            String gameId = createBasketballGame();
            String teamId = createTeam(gameId);

            GraphQlTester.Response response;
            Duration elapsed;
            try (Connection holder = dataSource.getConnection()) {
                holder.setAutoCommit(false);
                try {
                    lockRow(holder, "select id from game where id = ? for update", gameId);
                    long start = System.nanoTime();
                    response = stranger.tester()
                            .document("""
                                    mutation {
                                      updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s] } }) {
                                        __typename
                                      }
                                    }
                                    """.formatted(teamId, other.id()))
                            .execute();
                    elapsed = Duration.ofNanos(System.nanoTime() - start);
                } finally {
                    holder.rollback();
                }
            }

            assertForbidden(response);
            assertThat(elapsed).isLessThan(AT_ONCE);
        }

        @Test
        void stranger_batchAddsSelfAndAnother_individuals_isForbidden_selfNotAdded() {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());

            assertForbidden(addIndividuals(stranger, gameId, stranger.id(), other.id()));
            assertThat(individuals(gameId)).isEmpty();
        }

        @Test
        void owner_addGameParticipants_individuals_withAnUnknownUser_savesNothing() {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());

            addIndividuals(owner, gameId, other.id(), "999999")
                    .path("addGameParticipants.__typename")
                    .entity(String.class)
                    .isEqualTo("UserNotFoundError");
            assertThat(individuals(gameId)).isEmpty();
        }

        @Test
        void owner_addGameParticipants_individuals_threeOthers_allAdded() {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            Account third = account("daa-third");

            addIndividuals(owner, gameId, stranger.id(), other.id(), third.id())
                    .path("addGameParticipants.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantsResponse");
            assertThat(individuals(gameId)).containsExactlyInAnyOrder(stranger.id(), other.id(), third.id());
        }

        @Test
        void owner_batchListsTheSameUserTwice_addsThemOnce() {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());

            addIndividuals(owner, gameId, other.id(), other.id())
                    .path("addGameParticipants.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantsResponse");
            assertThat(individuals(gameId)).containsExactly(other.id());
        }
    }

    @Nested
    class BlockedAccounts {

        @Test
        void owner_addUser_accountThatBlockedTheOwner_returnsPlayerNotAddableError() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(other, owner);

            assertNotAddable(owner, addUserCall(teamId, other), "addUserToTeamInstance", other);
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void owner_addIndividual_accountTheOwnerBlocked_returnsTheSameErrorAndMessage() throws SQLException {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            block(owner, other);

            assertNotAddable(owner, addIndividualCall(gameId, other), "addGameParticipant", other);
            assertThat(individualRows(gameId)).isEmpty();
        }

        @Test
        void editor_addUser_accountThatBlockedTheOwner_succeeds_accountOnTheRoster() throws SQLException {
            String gameId = createBasketballGame();
            String teamId = createTeam(gameId);
            Account editor = editor(gameId);
            block(other, owner);

            assertTypename(
                    editor, addUserCall(teamId, other), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            assertThat(roster(teamId)).containsExactly(other.id());
        }

        @Test
        void editorAfterTransferringOwnership_addsAccountsBlockedWithTheNewOwner_bothDirections_succeed()
                throws SQLException {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            Account newOwner = other;
            Account blockedByTheNewOwner = account("daa-blocked-by-owner");
            Account blockerOfTheNewOwner = account("daa-blocker-of-owner");
            owner.tester()
                    .document("mutation { transferGameOwnership(input: { gameId: %s, userId: %s }) { __typename } }"
                            .formatted(gameId, newOwner.id()))
                    .execute()
                    .path("transferGameOwnership.__typename")
                    .entity(String.class)
                    .isEqualTo("TransferGameOwnershipResponse");
            block(newOwner, blockedByTheNewOwner);
            block(blockerOfTheNewOwner, newOwner);

            assertTypename(
                    owner,
                    addIndividualCall(gameId, blockedByTheNewOwner),
                    "addGameParticipant",
                    "AddGameParticipantResponse");
            assertTypename(
                    owner,
                    addIndividualCall(gameId, blockerOfTheNewOwner),
                    "addGameParticipant",
                    "AddGameParticipantResponse");
            assertThat(individualRows(gameId))
                    .containsExactlyInAnyOrder(blockedByTheNewOwner.id(), blockerOfTheNewOwner.id());
        }

        @Test
        void editor_addsTheOwner_whenTheOwnerBlockedTheEditor_returnsPlayerNotAddableError() throws SQLException {
            String gameId = createBasketballGame();
            String teamId = createTeam(gameId);
            Account editor = editor(gameId);
            block(owner, editor);

            assertNotAddable(editor, addUserCall(teamId, owner), "addUserToTeamInstance", owner);
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void editor_addUser_accountThatBlockedTheEditor_returnsPlayerNotAddableError() throws SQLException {
            String gameId = createBasketballGame();
            String teamId = createTeam(gameId);
            Account editor = editor(gameId);
            block(other, editor);

            assertNotAddable(editor, addUserCall(teamId, other), "addUserToTeamInstance", other);
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void owner_addUsers_twoBlockedOneFine_listsBothIds_nothingAdded() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            Account third = account("daa-third");
            block(third, owner);
            block(owner, stranger);

            assertNotAddable(
                    owner, addUsersCall(teamId, third, other, stranger), "addUsersToTeamInstance", stranger, third);
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void owner_addGameParticipants_individuals_listsAllBlocked_nothingSaved() throws SQLException {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            Account third = account("daa-third");
            block(stranger, owner);
            block(owner, third);

            assertNotAddable(
                    owner,
                    "addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s, %s, %s] } })"
                            .formatted(gameId, third.id(), other.id(), stranger.id()),
                    "addGameParticipants",
                    stranger,
                    third);
            assertThat(individualRows(gameId)).isEmpty();
        }

        @Test
        void owner_addGameParticipant_teamWithABlockedAccount_noTeamCreated() throws SQLException {
            String gameId = createBasketballGame();
            block(other, owner);

            assertNotAddable(
                    owner,
                    "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Team\", userIds: [%s, %s] } })"
                            .formatted(UUID.randomUUID(), gameId, stranger.id(), other.id()),
                    "addGameParticipant",
                    other);
            assertThat(ids("select id from team_instance where game_id = ?", gameId))
                    .isEmpty();
        }

        @Test
        void owner_updateGameParticipant_rosterAddingABlockedAccount_rosterUnchanged() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            assertTypename(
                    owner, addUserCall(teamId, stranger), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            block(other, owner);

            assertNotAddable(
                    owner,
                    "updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s, %s] } })"
                            .formatted(teamId, stranger.id(), other.id()),
                    "updateGameParticipant",
                    other);
            assertThat(roster(teamId)).containsExactly(stranger.id());
        }

        @Test
        void owner_updateGameParticipants_rosterAddingABlockedAccount_rosterUnchanged() throws SQLException {
            String gameId = createBasketballGame();
            String firstTeamId = createTeam(gameId);
            String secondTeamId = createTeam(gameId);
            Account third = account("daa-third");
            assertTypename(
                    owner,
                    addUserCall(firstTeamId, stranger),
                    "addUserToTeamInstance",
                    "AddUserToTeamInstanceResponse");
            block(other, owner);

            assertNotAddable(
                    owner,
                    ("updateGameParticipants(input: { teamInstances: { teamInstances: ["
                                    + " { id: %s, userIds: [%s, %s] }, { id: %s, userIds: [%s] } ] } })")
                            .formatted(firstTeamId, stranger.id(), third.id(), secondTeamId, other.id()),
                    "updateGameParticipants",
                    other);
            assertThat(roster(firstTeamId)).containsExactly(stranger.id());
            assertThat(roster(secondTeamId)).isEmpty();
        }

        @Test
        void owner_replacesRoster_keepingAMemberWhoLaterBlockedTheOwner_succeeds() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            assertTypename(owner, addUserCall(teamId, other), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            block(other, owner);

            assertTypename(
                    owner,
                    "updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s, %s] } })"
                            .formatted(teamId, other.id(), stranger.id()),
                    "updateGameParticipant",
                    "UpdateGameParticipantResponse");
            assertThat(roster(teamId)).containsExactlyInAnyOrder(other.id(), stranger.id());
        }

        @Test
        void owner_addsTwoAccountsWhoBlockEachOther_succeeds() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(stranger, other);

            assertTypename(
                    owner,
                    addUsersCall(teamId, stranger, other),
                    "addUsersToTeamInstance",
                    "AddUsersToTeamInstanceResponse");
            assertThat(roster(teamId)).containsExactlyInAnyOrder(stranger.id(), other.id());
        }

        @Test
        void accountThatBlockedTheOwner_selfJoinsThePublicGame_isRefused() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(other, owner);

            assertForbidden(other.tester()
                    .document("mutation { " + addUserCall(teamId, other) + " { __typename } }")
                    .execute());
            assertThat(roster(teamId).isEmpty()).as("nothing written").isTrue();
        }

        @Test
        void stranger_targetingABlockedPair_getsTheSameForbiddenAsForAnUnblockedPair() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            String singlesId = createTennisSinglesGameAndGetId(owner.tester());
            Account blocked = other;
            Account unblocked = account("daa-unblocked");
            block(blocked, stranger);

            Refusal teamBlocked = refusal(stranger, addUserCall(teamId, blocked));
            Refusal teamUnblocked = refusal(stranger, addUserCall(teamId, unblocked));
            Refusal singlesBlocked = refusal(stranger, addIndividualCall(singlesId, blocked));
            Refusal singlesUnblocked = refusal(stranger, addIndividualCall(singlesId, unblocked));

            assertThat(teamBlocked)
                    .isEqualTo(teamUnblocked)
                    .isEqualTo(singlesBlocked)
                    .isEqualTo(singlesUnblocked);
            assertThat(teamBlocked.classifications()).containsExactly("FORBIDDEN");
            assertThat(roster(teamId)).isEmpty();
            assertThat(individualRows(singlesId)).isEmpty();
        }
    }

    @Nested
    class UnknownAccounts {

        @Test
        void owner_addUsers_oneUnknownAmongExisting_userNotFoundAsForOneAccount_nothingSaved() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            Account unknown = unknownAccount(0);

            assertThat(userNotFound(owner, addUsersCall(teamId, other, unknown, stranger), "addUsersToTeamInstance"))
                    .isEqualTo(userNotFound(owner, addUserCall(teamId, unknown), "addUserToTeamInstance"))
                    .containsEntry("__typename", "UserNotFoundError")
                    .containsEntry("userId", unknown.id());
            assertThat(roster(teamId)).isEmpty();
            awaitEventPublicationsDrained();
            awaitNotificationCount(other.tester(), 0);
            awaitNotificationCount(stranger.tester(), 0);
        }

        @Test
        void owner_addUsers_severalUnknown_namesTheLowest() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            Account lower = unknownAccount(1);
            Account higher = unknownAccount(2);

            assertThat(userNotFound(owner, addUsersCall(teamId, higher, other, lower), "addUsersToTeamInstance"))
                    .containsEntry("__typename", "UserNotFoundError")
                    .containsEntry("userId", lower.id());
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void owner_addUsers_allUnknown_namesTheLowest() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            Account lower = unknownAccount(1);
            Account higher = unknownAccount(2);

            assertThat(userNotFound(owner, addUsersCall(teamId, higher, lower), "addUsersToTeamInstance"))
                    .containsEntry("__typename", "UserNotFoundError")
                    .containsEntry("userId", lower.id());
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void stranger_addUsers_getsTheSameForbiddenWhetherOrNotTheAccountsExist() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            Account unknown = unknownAccount(0);

            Refusal existing = refusal(stranger, addUsersCall(teamId, other));
            Refusal missing = refusal(stranger, addUsersCall(teamId, unknown));
            Refusal mixed = refusal(stranger, addUsersCall(teamId, other, unknown));

            assertThat(existing).isEqualTo(missing).isEqualTo(mixed);
            assertThat(existing.classifications()).containsExactly("FORBIDDEN");
            assertThat(roster(teamId)).isEmpty();
        }

        @Test
        void owner_addUsers_unknownAndAnAccountThatBlockedTheOwner_playerNotAddableNamesTheBlocker()
                throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(other, owner);

            assertNotAddable(owner, addUsersCall(teamId, other, unknownAccount(0)), "addUsersToTeamInstance", other);
            assertThat(roster(teamId)).isEmpty();
        }

        private Account unknownAccount(int offset) {
            return new Account(null, String.valueOf(Long.parseLong(other.id()) + 1_000_000 + offset));
        }
    }

    private static Map<String, Object> userNotFound(Account caller, String call, String field) {
        return caller.tester()
                .document("mutation { " + call + " { __typename ... on UserNotFoundError { message userId } } }")
                .execute()
                .path(field)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private record Refusal(List<Object> classifications, List<String> messages) {}

    private static Refusal refusal(Account caller, String call) {
        GraphQlTester.Response response = caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute();
        List<ResponseError> errors = new ArrayList<>();
        response.errors().satisfy(errors::addAll);
        response.path("$.data").valueIsNull();
        return new Refusal(
                errors.stream()
                        .map(error -> error.getExtensions().get("classification"))
                        .toList(),
                errors.stream().map(ResponseError::getMessage).toList());
    }

    private static void assertNotAddable(Account caller, String call, String field, Account... refused) {
        List<String> expected = Arrays.stream(refused)
                .map(account -> Long.valueOf(account.id()))
                .sorted()
                .map(String::valueOf)
                .toList();
        GraphQlTester.Response response = caller.tester()
                .document("mutation { " + call + " { __typename ... on PlayerNotAddableError { message userIds } } }")
                .execute();
        response.path(field + ".__typename").entity(String.class).isEqualTo("PlayerNotAddableError");
        response.path(field + ".message").entity(String.class).isEqualTo("These accounts can't be added to this game.");
        assertThat(response.path(field + ".userIds").entityList(String.class).get())
                .isEqualTo(expected);
    }

    private static void assertTypename(Account caller, String call, String field, String typename) {
        caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo(typename);
    }

    private static String addUserCall(String teamId, Account account) {
        return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String addUsersCall(String teamId, Account... accounts) {
        String userIds = Arrays.stream(accounts).map(Account::id).collect(Collectors.joining(", "));
        return "addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] })".formatted(teamId, userIds);
    }

    private static String addIndividualCall(String gameId, Account account) {
        return "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, account.id());
    }

    private static void block(Account blocker, Account blocked) {
        blocker.tester()
                .document("mutation { blockUser(input: { userId: %s }) { __typename } }".formatted(blocked.id()))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    private Account editor(String gameId) {
        Account editor = account("daa-editor");
        owner.tester()
                .document("mutation { addGameEditor(input: { gameId: %s, userId: %s }) { __typename } }"
                        .formatted(gameId, editor.id()))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");
        return editor;
    }

    private List<String> roster(String teamId) throws SQLException {
        return ids("select user_id from team_instance_members where team_instance_id = ? order by user_id", teamId);
    }

    private List<String> individualRows(String gameId) throws SQLException {
        return ids(
                "select user_id from individual_participant where game_id = ? and user_id is not null order by user_id",
                gameId);
    }

    private List<String> ids(String sql, String id) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, Long.parseLong(id));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    ids.add(String.valueOf(rows.getLong(1)));
                }
            }
        }
        return ids;
    }

    private static void assertForbidden(GraphQlTester.Response response) {
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .contains("FORBIDDEN"));
        response.path("$.data").valueIsNull();
    }

    private static void lockRow(Connection holder, String sql, String id) throws SQLException {
        try (PreparedStatement statement = holder.prepareStatement(sql)) {
            statement.setLong(1, Long.parseLong(id));
            try (ResultSet locked = statement.executeQuery()) {
                assertThat(locked.next()).isTrue();
            }
        }
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester).toString());
    }

    private String createBasketballGame() {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createTeam(String gameId) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Team" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private static GraphQlTester.Response addIndividuals(Account caller, String gameId, String... userIds) {
        return caller.tester()
                .document("""
                        mutation {
                          addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } }) { __typename }
                        }
                        """.formatted(gameId, String.join(", ", userIds)))
                .execute();
    }

    private List<String> individuals(String gameId) {
        return owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant { participant { ... on User { id } } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node.participant.id")
                .entityList(String.class)
                .get();
    }
}
