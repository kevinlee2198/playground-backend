package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Map;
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

class AthleticProfileVisibilityIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate BIRTH_DATE = LocalDate.of(1990, 5, 15);
    private static final double HEIGHT = 180.5;
    private static final double WEIGHT = 75.25;
    private static final ParameterizedTypeReference<Map<String, Object>> USER_FIELDS =
            new ParameterizedTypeReference<>() {};

    private record Account(HttpGraphQlTester tester, Long id, String username) {}

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Nested
    class ProfileQuery {

        private Account target;
        private Account stranger;
        private Account follower;

        @BeforeEach
        void provisionAccounts() {
            target = account("apv-target");
            stranger = account("apv-stranger");
            follower = account("apv-follower");
            followUser(follower.tester(), target.id());
        }

        @ParameterizedTest(name = "{0}: signedOut={1}, stranger={2}, follower={3}, self=true")
        @CsvSource({
            "PUBLIC,         true,  true,  true",
            "FOLLOWERS_ONLY, false, false, true",
            "PRIVATE,        false, false, false"
        })
        void publicProfile_matrix(
                String athleticVisibility, boolean signedOut, boolean strangerSees, boolean followerSees) {
            setAthleticProfile(target, "athleticProfileVisibility: " + athleticVisibility);

            assertAthleticFields(profile(graphQlTester, target), signedOut);
            assertAthleticFields(profile(stranger.tester(), target), strangerSees);
            assertAthleticFields(profile(follower.tester(), target), followerSees);
            assertAthleticFields(profile(target.tester(), target), true);
        }

        @Test
        void privateProfile_athleticPublic_visibleToFollowerAndSelfOnly() {
            setAthleticProfile(target, "athleticProfileVisibility: PUBLIC");
            setProfilePrivate(target);

            assertAthleticFields(profile(graphQlTester, target), false);
            assertAthleticFields(profile(stranger.tester(), target), false);
            assertAthleticFields(profile(follower.tester(), target), true);
            assertAthleticFields(profile(target.tester(), target), true);
        }

        @Test
        void privateProfile_followersOnly_pendingFollowRequest_isHidden() {
            setAthleticProfile(target, "athleticProfileVisibility: FOLLOWERS_ONLY");
            setProfilePrivate(target);
            sendFollowRequest(stranger, target);

            assertAthleticFields(profile(stranger.tester(), target), false);
            assertAthleticFields(profile(follower.tester(), target), true);
        }

        @Test
        void neverTouchedTheSetting_isHiddenFromAStranger() {
            setAthleticProfile(target, "");

            assertAthleticFields(profile(stranger.tester(), target), false);
            assertAthleticFields(profile(graphQlTester, target), false);
            assertAthleticFields(profile(target.tester(), target), true);
        }

        @Test
        void visibleWithoutABirthDate_ageIsNull_heightAndWeightShown() {
            Account noBirthDate = account("apv-no-birth-date");
            noBirthDate
                    .tester()
                    .document("""
                            mutation {
                              updateAthleticProfile(input: {
                                height: %s, weight: %s, athleticProfileVisibility: PUBLIC
                              }) { __typename }
                            }
                            """.formatted(HEIGHT, WEIGHT))
                    .execute()
                    .path("updateAthleticProfile.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateAthleticProfileResponse");

            Map<String, Object> fields = profile(stranger.tester(), noBirthDate);

            assertThat(fields.get("birthDate")).isNull();
            assertThat(fields.get("age")).isNull();
            assertThat(fields.get("height")).isEqualTo(HEIGHT);
            assertThat(fields.get("weight")).isEqualTo(WEIGHT);
        }
    }

    @Nested
    class FollowingList {

        private Account viewer;

        @BeforeEach
        void provisionViewer() {
            viewer = account("apv-viewer");
        }

        @Test
        void oneResponse_mixesShownAndHiddenUsers() {
            Account shown = account("apv-shown");
            Account followersOnly = account("apv-followers-only");
            Account hidden = account("apv-hidden");
            setAthleticProfile(shown, "athleticProfileVisibility: PUBLIC");
            setAthleticProfile(followersOnly, "athleticProfileVisibility: FOLLOWERS_ONLY");
            setAthleticProfile(hidden, "athleticProfileVisibility: PRIVATE");
            followUser(viewer.tester(), shown.id());
            followUser(viewer.tester(), followersOnly.id());
            followUser(viewer.tester(), hidden.id());

            List<Map<String, Object>> followed = following(viewer.tester(), viewer);

            assertThat(followed).hasSize(3);
            assertAthleticFields(byId(followed, shown), true);
            assertAthleticFields(byId(followed, followersOnly), true);
            assertAthleticFields(byId(followed, hidden), false);
        }

        @Test
        void noPreferencesRow_athleticPublic_isVisibleToAStrangerAndSignedOut() {
            Account target = account("apv-target");
            Account stranger = account("apv-stranger");
            setAthleticProfile(target, "athleticProfileVisibility: PUBLIC");
            followUser(viewer.tester(), target.id());
            deletePreferencesRow(target);

            assertAthleticFields(byId(following(stranger.tester(), viewer), target), true);
            assertAthleticFields(byId(following(graphQlTester, viewer), target), true);
        }

        private static List<Map<String, Object>> following(HttpGraphQlTester reader, Account owner) {
            GraphQlTester.Response response =
                    reader.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges { node { following { id birthDate age height weight } } }
                                }
                              }
                            }
                            """.formatted(owner.id())).execute();
            response.errors().verify();
            return response.path("user.following.edges[*].node.following")
                    .entityList(USER_FIELDS)
                    .get();
        }

        private static Map<String, Object> byId(List<Map<String, Object>> users, Account account) {
            return users.stream()
                    .filter(user -> account.id().toString().equals(user.get("id")))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester), sub);
    }

    private static void setAthleticProfile(Account account, String extraInput) {
        account.tester()
                .document("""
                        mutation {
                          updateAthleticProfile(input: {
                            birthDate: "%s", height: %s, weight: %s %s
                          }) { __typename }
                        }
                        """.formatted(BIRTH_DATE, HEIGHT, WEIGHT, extraInput))
                .execute()
                .path("updateAthleticProfile.__typename")
                .entity(String.class)
                .isEqualTo("UpdateAthleticProfileResponse");
    }

    private static void setProfilePrivate(Account account) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                            ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                          }
                        }
                        """)
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo("PRIVATE");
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

    private static Map<String, Object> profile(HttpGraphQlTester viewer, Account target) {
        GraphQlTester.Response response =
                viewer.document("""
                        query {
                          user(input: { id: %d }) { id birthDate age height weight }
                        }
                        """.formatted(target.id())).execute();
        response.errors().verify();
        return response.path("user").entity(USER_FIELDS).get();
    }

    private static void assertAthleticFields(Map<String, Object> user, boolean visible) {
        if (visible) {
            assertThat(user.get("birthDate")).isEqualTo(BIRTH_DATE.toString());
            assertThat(user.get("age"))
                    .isEqualTo(Period.between(BIRTH_DATE, LocalDate.now()).getYears());
            assertThat(user.get("height")).isEqualTo(HEIGHT);
            assertThat(user.get("weight")).isEqualTo(WEIGHT);
        } else {
            assertThat(user)
                    .containsEntry("birthDate", null)
                    .containsEntry("age", null)
                    .containsEntry("height", null)
                    .containsEntry("weight", null);
        }
    }
}
