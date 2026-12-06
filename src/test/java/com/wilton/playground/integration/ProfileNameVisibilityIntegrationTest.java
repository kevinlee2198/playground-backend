package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.service.UserPreferencesService;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class ProfileNameVisibilityIntegrationTest extends AbstractIntegrationTest {

    private static final String FIRST_NAME = "Test";
    private static final String LAST_NAME = "User";
    private static final String BIOGRAPHY = "Pickup on Sundays";
    private static final String NAME_FIELDS = "id firstName lastName biography";
    private static final ParameterizedTypeReference<Map<String, Object>> USER_FIELDS =
            new ParameterizedTypeReference<>() {};

    private record Account(HttpGraphQlTester tester, Long id) {}

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserPreferencesService userPreferencesService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Account target;
    private Account stranger;
    private Account follower;

    @BeforeEach
    void provisionAccounts() {
        target = account("pnv-target");
        stranger = account("pnv-stranger");
        follower = account("pnv-follower");
        followUser(follower.tester(), target.id());
    }

    @Nested
    class ProfileQuery {

        @ParameterizedTest(name = "{0}: signedOut={1}, stranger={2}, follower={3}, self=true")
        @CsvSource({"PUBLIC,  true,  true,  true", "PRIVATE, false, false, true"})
        void matrix(String visibility, boolean signedOut, boolean strangerSees, boolean followerSees) {
            setProfileVisibility(target, visibility);

            assertNameFields(profile(graphQlTester, target), signedOut);
            assertNameFields(profile(stranger.tester(), target), strangerSees);
            assertNameFields(profile(follower.tester(), target), followerSees);
            assertNameFields(profile(target.tester(), target), true);
        }

        @Test
        void private_pendingFollowRequest_isHidden() {
            setProfileVisibility(target, "PRIVATE");
            sendFollowRequest(stranger, target);

            assertNameFields(profile(stranger.tester(), target), false);
        }

        @Test
        void noPreferencesRow_isVisibleToAStrangerAndSignedOut() {
            deletePreferencesRow(target);

            assertNameFields(profile(stranger.tester(), target), true);
            assertNameFields(profile(graphQlTester, target), true);
        }
    }

    @Nested
    class EarlierMaskedPaths {

        @Test
        void searchUsers_masksThePrivateUser_showsThePublicOne() {
            Account publicUser = account("pnv-search-public");
            Account privateUser = account("pnv-search-private");
            setProfileVisibility(privateUser, "PRIVATE");

            GraphQlTester.Response response =
                    stranger.tester().document("""
                            query {
                              searchUsers(input: { query: "pnv-search" }, first: 10) {
                                edges { node { %s } }
                              }
                            }
                            """.formatted(NAME_FIELDS)).execute();
            response.errors().verify();
            List<Map<String, Object>> users = response.path("searchUsers.edges[*].node")
                    .entityList(USER_FIELDS)
                    .get();

            assertNameFields(byId(users, publicUser), true);
            assertNameFields(byId(users, privateUser), false);
        }

        @Test
        void followingList_masksThePrivateUser_showsThePublicOne() {
            Account publicUser = account("pnv-following-public");
            followUser(follower.tester(), publicUser.id());
            setProfileVisibility(target, "PRIVATE");

            List<Map<String, Object>> strangerView = following(stranger.tester(), follower);
            assertNameFields(byId(strangerView, publicUser), true);
            assertNameFields(byId(strangerView, target), false);

            List<Map<String, Object>> followerView = following(follower.tester(), follower);
            assertNameFields(byId(followerView, target), true);
        }

        private static List<Map<String, Object>> following(GraphQlTester reader, Account owner) {
            GraphQlTester.Response response =
                    reader.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) { edges { node { following { %s } } } }
                              }
                            }
                            """.formatted(owner.id(), NAME_FIELDS)).execute();
            response.errors().verify();
            return response.path("user.following.edges[*].node.following")
                    .entityList(USER_FIELDS)
                    .get();
        }
    }

    @Nested
    class OtherPaths {

        @Test
        void individualRoster_privateHiddenFromStrangerAndSignedOut_shownToFollower() {
            String gameId = tennisGame(target, target, stranger);
            setProfileVisibility(target, "PRIVATE");

            List<Map<String, Object>> strangerView = individualRoster(stranger.tester(), gameId);
            assertNameFields(byId(strangerView, target), false);
            assertNameFields(byId(strangerView, stranger), true);

            List<Map<String, Object>> signedOutView = individualRoster(graphQlTester, gameId);
            assertNameFields(byId(signedOutView, target), false);
            assertNameFields(byId(signedOutView, stranger), true);

            List<Map<String, Object>> followerView = individualRoster(follower.tester(), gameId);
            assertNameFields(byId(followerView, target), true);
            assertNameFields(byId(followerView, stranger), true);
        }

        @Test
        void individualRoster_overAnAnonymousWebSocket_privateHidden_publicShown() {
            String gameId = tennisGame(target, target, stranger);
            setProfileVisibility(target, "PRIVATE");

            List<Map<String, Object>> anonymousView = individualRoster(unauthenticatedWsTester(), gameId);

            assertNameFields(byId(anonymousView, target), false);
            assertNameFields(byId(anonymousView, stranger), true);
        }

        @Test
        void teamRosterAndGuestAddedBy_privateHiddenFromStranger_shownToFollower() {
            String gameId = basketballGame(target);
            String teamId = addTeam(target, gameId, target);
            addGuest(target, teamId);
            setProfileVisibility(target, "PRIVATE");

            assertNameFields(teamRosterUser(stranger.tester(), gameId), false);
            assertNameFields(guestAddedBy(stranger.tester(), gameId), false);
            assertNameFields(teamRosterUser(follower.tester(), gameId), true);
            assertNameFields(guestAddedBy(follower.tester(), gameId), true);
        }

        @Test
        void invitationInviter_privateHiddenFromAStrangerInvitee_shownToAFollowerInvitee() {
            String gameId = tennisGame(target);
            invite(target, gameId, stranger);
            invite(target, gameId, follower);
            setProfileVisibility(target, "PRIVATE");

            assertNameFields(inviter(stranger.tester(), gameId), false);
            assertNameFields(inviter(follower.tester(), gameId), true);
        }

        private static List<Map<String, Object>> individualRoster(GraphQlTester reader, String gameId) {
            GraphQlTester.Response response =
                    reader.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges { node { ... on IndividualParticipant { participant { ... on User { %s } } } } }
                                }
                              }
                            }
                            """.formatted(gameId, NAME_FIELDS)).execute();
            response.errors().verify();
            return response.path("game.participants.edges[*].node.participant")
                    .entityList(USER_FIELDS)
                    .get();
        }

        private static GraphQlTester.Response teamGame(GraphQlTester reader, String gameId) {
            GraphQlTester.Response response = reader.document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) {
                                  edges { node { ... on TeamInstance {
                                    roster { %s }
                                    guests { addedBy { %s } }
                                  } } }
                                }
                              }
                            }
                            """.formatted(gameId, NAME_FIELDS, NAME_FIELDS))
                    .execute();
            response.errors().verify();
            return response;
        }

        private static Map<String, Object> teamRosterUser(GraphQlTester reader, String gameId) {
            return teamGame(reader, gameId)
                    .path("game.participants.edges[0].node.roster[0]")
                    .entity(USER_FIELDS)
                    .get();
        }

        private static Map<String, Object> guestAddedBy(GraphQlTester reader, String gameId) {
            return teamGame(reader, gameId)
                    .path("game.participants.edges[0].node.guests[0].addedBy")
                    .entity(USER_FIELDS)
                    .get();
        }

        private static Map<String, Object> inviter(GraphQlTester reader, String gameId) {
            GraphQlTester.Response response =
                    reader.document("""
                            query {
                              game(id: %s) { viewerInvitation { inviter { %s } } }
                            }
                            """.formatted(gameId, NAME_FIELDS)).execute();
            response.errors().verify();
            return response.path("game.viewerInvitation.inviter")
                    .entity(USER_FIELDS)
                    .get();
        }
    }

    @Nested
    class StatementCount {

        private static final String ATHLETIC_FIELDS = "birthDate age height weight";

        private record Mix(Account viewer, Set<Long> ids, Set<Long> visible) {}

        @Test
        void filterProfileVisible_runsTheSameStatementCountForFiveAndFifteenUsers() {
            Mix five = mix("pnv-sc-a", 1);
            Mix fifteen = mix("pnv-sc-b", 3);
            awaitEventPublicationsCompleted();

            long fiveStatements = preparedStatements(() -> assertThat(userPreferencesService.filterProfileVisible(
                            five.ids(), TestConstants.principal(five.viewer().id())))
                    .isEqualTo(five.visible()));
            long fifteenStatements = preparedStatements(() -> assertThat(userPreferencesService.filterProfileVisible(
                            fifteen.ids(),
                            TestConstants.principal(fifteen.viewer().id())))
                    .isEqualTo(fifteen.visible()));

            assertSoftly(softly -> {
                softly.assertThat(fifteenStatements)
                        .as("statements for 15 users (5 users ran %d)", fiveStatements)
                        .isEqualTo(fiveStatements);
                softly.assertThat(fiveStatements).as("statements").isEqualTo(2);
            });
        }

        @Test
        void followingList_addsTwoStatementsForTheNames_andFiveWithTheAthleticFields_atAnySize() {
            Mix five = mix("pnv-sc-c", 1);
            Mix fifteen = mix("pnv-sc-d", 3);
            awaitEventPublicationsCompleted();

            assertSoftly(softly -> {
                for (Mix mix : List.of(five, fifteen)) {
                    long base = preparedStatements(() -> following(mix, "id"));
                    long names = preparedStatements(() -> following(mix, NAME_FIELDS));
                    long all = preparedStatements(() -> following(mix, NAME_FIELDS + " " + ATHLETIC_FIELDS));
                    softly.assertThat(names - base)
                            .as("name statements for %d users", mix.ids().size())
                            .isEqualTo(2);
                    softly.assertThat(all - base)
                            .as(
                                    "name and athletic statements for %d users",
                                    mix.ids().size())
                            .isEqualTo(5);
                }
            });
        }

        private Mix mix(String prefix, int scale) {
            Account viewer = account(prefix + "-viewer");
            Set<Long> ids = new HashSet<>();
            Set<Long> visible = new HashSet<>();
            for (int i = 0; i < scale; i++) {
                Account publicProfile = account(prefix + "-public-" + i);
                setAthleticPublic(publicProfile);
                followUser(viewer.tester(), publicProfile.id());
                ids.add(publicProfile.id());
                visible.add(publicProfile.id());
                for (int j = 0; j < 2; j++) {
                    Account followed = account(prefix + "-followed-" + i + "-" + j);
                    setAthleticPublic(followed);
                    followUser(viewer.tester(), followed.id());
                    setProfileVisibility(followed, "PRIVATE");
                    ids.add(followed.id());
                    visible.add(followed.id());

                    Account notFollowed = account(prefix + "-not-followed-" + i + "-" + j);
                    setProfileVisibility(notFollowed, "PRIVATE");
                    ids.add(notFollowed.id());
                }
            }
            return new Mix(viewer, ids, visible);
        }

        private static void following(Mix mix, String fields) {
            GraphQlTester.Response response = mix.viewer()
                    .tester()
                    .document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 20) { edges { node { following { %s } } } }
                              }
                            }
                            """.formatted(mix.viewer().id(), fields))
                    .execute();
            response.errors().verify();
            assertThat(response.path("user.following.edges")
                            .entityList(Object.class)
                            .get())
                    .hasSize(mix.visible().size());
        }

        private static void setAthleticPublic(Account account) {
            account.tester()
                    .document("""
                            mutation {
                              updateAthleticProfile(input: {
                                birthDate: "1990-05-15", height: 180.5, weight: 75.25, athleticProfileVisibility: PUBLIC
                              }) { __typename }
                            }
                            """)
                    .execute()
                    .path("updateAthleticProfile.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateAthleticProfileResponse");
        }

        private void awaitEventPublicationsCompleted() {
            Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .until(() -> jdbcTemplate.queryForObject(
                                    "SELECT count(*) FROM event_publication WHERE completion_date IS NULL", Long.class)
                            == 0L);
        }

        private long preparedStatements(Runnable call) {
            Statistics statistics =
                    entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
            boolean wasEnabled = statistics.isStatisticsEnabled();
            statistics.setStatisticsEnabled(true);
            statistics.clear();
            try {
                call.run();
                return statistics.getPrepareStatementCount();
            } finally {
                statistics.setStatisticsEnabled(wasEnabled);
            }
        }
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        Long id = getCurrentUserId(tester);
        tester.document("""
                        mutation {
                          updateUser(input: { biography: "%s" }) {
                            ... on UpdateUserResponse { user { biography } }
                          }
                        }
                        """.formatted(BIOGRAPHY))
                .execute()
                .path("updateUser.user.biography")
                .entity(String.class)
                .isEqualTo(BIOGRAPHY);
        return new Account(tester, id);
    }

    private static void setProfileVisibility(Account account, String visibility) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: %s }) {
                            ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                          }
                        }
                        """.formatted(visibility))
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo(visibility);
    }

    private static void sendFollowRequest(Account requester, Account target) {
        requester
                .tester()
                .document("""
                        mutation {
                          followUser(input: { userId: %d }) { __typename }
                        }
                        """.formatted(target.id()))
                .execute()
                .path("followUser.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestSentResponse");
    }

    private void deletePreferencesRow(Account account) {
        assertThat(jdbcTemplate.update("DELETE FROM user_preferences WHERE user_id = ?", account.id()))
                .isEqualTo(1);
    }

    private String tennisGame(Account owner, Account... players) {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        if (players.length == 0) {
            return gameId;
        }
        StringBuilder userIds = new StringBuilder();
        for (Account player : players) {
            userIds.append(player.id()).append(' ');
        }
        assertTypename(
                owner,
                "addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } })".formatted(gameId, userIds),
                "AddGameParticipantsResponse");
        return gameId;
    }

    private static String basketballGame(Account owner) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z", metadata: { format: FIVE_ON_FIVE }, visibility: PUBLIC
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static String addTeam(Account owner, String gameId, Account player) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team", userIds: [%d] } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId, player.id()))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private static void addGuest(Account owner, String teamId) {
        assertTypename(
                owner,
                "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"Dave\" })".formatted(teamId),
                "AddGuestToTeamInstanceResponse");
    }

    private static void invite(Account owner, String gameId, Account invitee) {
        assertTypename(
                owner,
                "sendGameInvitation(input: { gameId: %s, userId: %d })".formatted(gameId, invitee.id()),
                "SendGameInvitationResponse");
    }

    private static void assertTypename(Account account, String mutation, String typename) {
        account.tester()
                .document("mutation { result: %s { __typename } }".formatted(mutation))
                .execute()
                .path("result.__typename")
                .entity(String.class)
                .isEqualTo(typename);
    }

    private static Map<String, Object> profile(GraphQlTester viewer, Account target) {
        GraphQlTester.Response response =
                viewer.document("""
                        query {
                          user(input: { id: %d }) { %s }
                        }
                        """.formatted(target.id(), NAME_FIELDS)).execute();
        response.errors().verify();
        return response.path("user").entity(USER_FIELDS).get();
    }

    private static Map<String, Object> byId(List<Map<String, Object>> users, Account account) {
        return users.stream()
                .filter(user -> account.id().toString().equals(user.get("id")))
                .findFirst()
                .orElseThrow();
    }

    private static void assertNameFields(Map<String, Object> user, boolean visible) {
        if (visible) {
            assertThat(user)
                    .containsEntry("firstName", FIRST_NAME)
                    .containsEntry("lastName", LAST_NAME)
                    .containsEntry("biography", BIOGRAPHY);
        } else {
            assertThat(user)
                    .containsEntry("firstName", null)
                    .containsEntry("lastName", null)
                    .containsEntry("biography", null);
        }
    }
}
