package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * User-initiated adds authorize first, on unlocked rows: a caller who may not make the add is refused at once, even
 * while another transaction holds the row the write would lock, and a batch of singles players is all or nothing.
 * Real Cerbos.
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

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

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
