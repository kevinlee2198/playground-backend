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
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * User-initiated adds authorize first, on unlocked rows: a caller who may not make the add is refused at once, even
 * while another transaction holds the row the write would lock, and a batch of singles players is all or nothing.
 * Authorized adds of someone else then refuse accounts blocked across the caller or the owner. Real Cerbos.
 */
class DirectAddAdmissionIntegrationTest extends AbstractIntegrationTest {

    /** Well under the database {@code lock_timeout} of 10 s, which a caller queued on the lock would wait out. */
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

        /** Guard. */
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

        /** Guard: the input binds to a set, so a repeated id is added once. */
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

    /**
     * An authorized caller adding someone else is refused accounts that block, or are blocked by, the caller, with one
     * answer that gives no reason and no direction. Nothing in the request is saved, which each
     * refusal checks in the tables themselves.
     */
    @Nested
    class BlockedAccounts {

        @Test
        void owner_addUser_accountThatBlockedTheOwner_returnsPlayerNotAddableError() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(other, owner);

            assertNotAddable(owner, addUserCall(teamId, other), "addUserToTeamInstance", other);
            assertThat(roster(teamId)).isEmpty();
        }

        /** The other direction gets the identical answer. */
        @Test
        void owner_addIndividual_accountTheOwnerBlocked_returnsTheSameErrorAndMessage() throws SQLException {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            block(owner, other);

            assertNotAddable(owner, addIndividualCall(gameId, other), "addGameParticipant", other);
            assertThat(individualRows(gameId)).isEmpty();
        }

        /** Only the caller's blocks count: a block between the added account and the game's owner does not. */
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

        /**
         * Ownership can be handed to any account, which leaves the old owner an editor. That editor's adds still check
         * only the editor's own blocks, so they cannot reveal whom the new owner blocks, or who blocks the new owner.
         */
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

        /** A manager adding the owner: the owner is then an added account, and the caller is on the other side. */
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
                    "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Team\", userIds: [%s, %s] } })"
                            .formatted(gameId, stranger.id(), other.id()),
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

        /** Guard: only newly added accounts are checked, so keeping a member who has since blocked the owner works. */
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

        /** Guard: a block between two added accounts, neither the caller nor the owner, is not checked. */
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

        /** Guard: an account adding itself is not checked. */
        @Test
        void accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds() throws SQLException {
            String teamId = createTeam(createBasketballGame());
            block(other, owner);

            assertTypename(other, addUserCall(teamId, other), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            assertThat(roster(teamId)).containsExactly(other.id());
        }

        /**
         * Guard (pins the order): a caller who may not make the add gets the same FORBIDDEN whether or not the target
         * has blocked the caller, so the refusal cannot be used to learn about blocks.
         */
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

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** The top-level errors of a refused call, which must carry no data: what the caller can compare. */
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

    /** {@code call} answers PlayerNotAddableError with the fixed message, listing {@code refused} ascending by id. */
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

    /** A new account the owner made an editor of {@code gameId}. */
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

    /** The team's members, read from the table, ascending. */
    private List<String> roster(String teamId) throws SQLException {
        return ids("select user_id from team_instance_members where team_instance_id = ? order by user_id", teamId);
    }

    /** The game's account-backed individual participants, read from the table, ascending. */
    private List<String> individualRows(String gameId) throws SQLException {
        return ids(
                "select user_id from individual_participant where game_id = ? and user_id is not null order by user_id",
                gameId);
    }

    /** The first column of the rows {@code sql} selects for the one id parameter. */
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

    /** FORBIDDEN at the top level, and no data. */
    private static void assertForbidden(GraphQlTester.Response response) {
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .contains("FORBIDDEN"));
        response.path("$.data").valueIsNull();
    }

    /** Locks the row {@code sql} selects, failing if it selects none (so the test cannot pass while locking nothing). */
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
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    /** One empty team on {@code gameId}, made by the owner. */
    private String createTeam(String gameId) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId))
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

    /** The user ids of the game's individual participants, as the owner reads them. */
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
