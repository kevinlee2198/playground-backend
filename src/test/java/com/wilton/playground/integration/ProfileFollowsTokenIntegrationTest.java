package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class ProfileFollowsTokenIntegrationTest extends AbstractIntegrationTest {

    private static final String SUB = "pft-person";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long userId;

    @BeforeEach
    void setUp() {
        userId = getCurrentUserId(withToken("pft-old", "pft-old@example.com", true, "OldFirst", "OldLast"));
    }

    @Test
    void newVerifiedEmailUsernameAndNames_showInTheSameRequest_andTheDisplayNameStays() {
        HttpGraphQlTester changed = withToken("pft-new", "pft-new@example.com", true, "NewFirst", "NewLast");

        assertThat(me(changed)).isEqualTo(profile("pft-new", "pft-new@example.com", "NewFirst", "NewLast"));
        assertThat(getCurrentUserId(changed)).isEqualTo(userId);
    }

    @Test
    void newUnverifiedEmail_keepsTheOldOne() {
        HttpGraphQlTester changed = withToken("pft-old", "pft-new@example.com", false, "OldFirst", "OldLast");

        assertThat(me(changed)).isEqualTo(profile("pft-old", "pft-old@example.com", "OldFirst", "OldLast"));
    }

    @Test
    void usernameAnotherRowHolds_staysUntilThatRowGivesItUp_whileTheRestChanges() {
        provisionUser(authenticatedTester("pft-holder", "pft-held"));
        HttpGraphQlTester changed = withToken("pft-held", "pft-new@example.com", true, "NewFirst", "NewLast");

        assertThat(me(changed)).isEqualTo(profile("pft-old", "pft-new@example.com", "NewFirst", "NewLast"));

        provisionUser(authenticatedTester("pft-holder", "pft-moved-on"));
        HttpGraphQlTester renewed = withToken("pft-held", "pft-new@example.com", true, "NewFirst", "NewLast");

        assertThat(me(renewed)).isEqualTo(profile("pft-held", "pft-new@example.com", "NewFirst", "NewLast"));
    }

    @Test
    void twoRequestsAtOnceWithTheSameNewValues_bothSucceed() throws Exception {
        HttpGraphQlTester changed = withToken("pft-new", "pft-new@example.com", true, "NewFirst", "NewLast");

        List<String> usernames;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "user " + userId,
                () -> jdbcTemplate.queryForObject(
                        "select id from playground_user where id = ? for update", Long.class, userId))) {
            usernames = gate.runInQueueOrder(() -> username(changed), () -> username(changed));
        }

        assertThat(usernames).containsExactly("pft-new", "pft-new");
    }

    private HttpGraphQlTester withToken(
            String username, String email, boolean emailVerified, String firstName, String lastName) {
        return authenticatedTester(SUB, username, email, emailVerified, firstName, lastName);
    }

    private static Map<String, String> me(HttpGraphQlTester tester) {
        return tester.document("query { me { username email firstName lastName displayName } }")
                .execute()
                .path("me")
                .entity(new ParameterizedTypeReference<Map<String, String>>() {})
                .get();
    }

    private static String username(HttpGraphQlTester tester) {
        return me(tester).get("username");
    }

    private static Map<String, String> profile(String username, String email, String firstName, String lastName) {
        return Map.of(
                "username",
                username,
                "email",
                email,
                "firstName",
                firstName,
                "lastName",
                lastName,
                "displayName",
                "pft-old");
    }
}
