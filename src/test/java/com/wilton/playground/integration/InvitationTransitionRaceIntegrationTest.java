package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Two requests that change the same invitation at once: the first to commit keeps its answer, and the second gets
 * the answer it would get had it arrived after the first. A holder locks the invitation row; both real GraphQL
 * requests queue behind it in a known order ({@link GameRowLockGate#runInQueueOrder}), so the first queued commits
 * first.
 */
class InvitationTransitionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Caller admin;
    private Caller invitee;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void setUp() {
        admin = provisioned("itr-admin");
        invitee = provisioned("itr-invitee");
        leagues = new LeagueTestFixtures(admin.tester());
    }

    @Test
    void acceptFirst_revokeSecond_acceptStands_revokeIsAlreadyResponded() throws Exception {
        Long leagueId = newLeague("Accept Then Revoke");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers = queuedOnInvitation(invitationId, () -> accept(invitationId), () -> revoke(invitationId));

        assertThat(answers).containsExactly("AcceptInvitationResponse", "InvitationAlreadyRespondedError");
        assertAcceptedByInvitee(invitationId, leagueId);
    }

    @Test
    void revokeFirst_acceptSecond_acceptIsAlreadyResponded_noMembership() throws Exception {
        Long leagueId = newLeague("Revoke Then Accept");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers = queuedOnInvitation(invitationId, () -> revoke(invitationId), () -> accept(invitationId));

        assertThat(answers).containsExactly("RevokeInvitationResponse", "InvitationAlreadyRespondedError");
        assertThat(invitation(invitationId)).containsEntry("status", "REVOKED");
        assertThat(memberships(leagueId)).isZero();
    }

    @Test
    void declineFirst_acceptSecond_acceptIsAlreadyResponded_noMembership() throws Exception {
        Long leagueId = newLeague("Decline Then Accept");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers =
                queuedOnInvitation(invitationId, () -> decline(invitationId), () -> accept(invitationId));

        assertThat(answers).containsExactly("DeclineInvitationResponse", "InvitationAlreadyRespondedError");
        assertThat(invitation(invitationId)).containsEntry("status", "DECLINED");
        assertThat(memberships(leagueId)).isZero();
    }

    @Test
    void revokeFirst_declineSecond_declineIsAlreadyResponded() throws Exception {
        Long leagueId = newLeague("Revoke Then Decline");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers =
                queuedOnInvitation(invitationId, () -> revoke(invitationId), () -> decline(invitationId));

        assertThat(answers).containsExactly("RevokeInvitationResponse", "InvitationAlreadyRespondedError");
        assertThat(invitation(invitationId)).containsEntry("status", "REVOKED");
    }

    @Test
    void revokeFirst_resendSecond_resendIsAlreadyResponded_expiryUnchanged() throws Exception {
        Long leagueId = newLeague("Revoke Then Resend");
        Long invitationId = sendInvitation(leagueId);
        Object expiresAt = invitation(invitationId).get("expires_at");

        List<String> answers = queuedOnInvitation(invitationId, () -> revoke(invitationId), () -> resend(invitationId));

        assertThat(answers).containsExactly("RevokeInvitationResponse", "InvitationAlreadyRespondedError");
        assertThat(invitation(invitationId)).containsEntry("status", "REVOKED").containsEntry("expires_at", expiresAt);
    }

    @Test
    void sameInviteeAcceptsTwiceAtOnce_oneAcceptsOnce_otherIsAlreadyResponded() throws Exception {
        Long leagueId = newLeague("Double Accept");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers = queuedOnInvitation(invitationId, () -> accept(invitationId), () -> accept(invitationId));

        assertThat(answers).containsExactly("AcceptInvitationResponse", "InvitationAlreadyRespondedError");
        assertAcceptedByInvitee(invitationId, leagueId);
        // The accepted event ran once: the inviter has one acceptance notification.
        awaitEventPublicationsCompleted();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where user_id = ? and template = 'INVITATION_ACCEPTED'",
                        Integer.class,
                        admin.id()))
                .isOne();
    }

    /** A send to someone who has just accepted sends them a new invitation and leaves the accepted one alone. */
    @Test
    void acceptFirst_sendToSameInviteeSecond_acceptedRowStays_sendCreatesANewSentInvitation() throws Exception {
        Long leagueId = newLeague("Accept Then Send");
        Long invitationId = sendInvitation(leagueId);

        List<String> answers = queuedOnInvitation(
                invitationId, () -> accept(invitationId), () -> typename(admin, sendInvitationsCall(leagueId)));

        assertThat(answers).containsExactly("AcceptInvitationResponse", "SendInvitationsResponse");
        assertAcceptedByInvitee(invitationId, leagueId);
        List<Map<String, Object>> invitations = jdbcTemplate.queryForList(
                "select id, status from invitation where owner_type = 'LEAGUE' and owner_id = ? and invitee_user_id = ?",
                leagueId,
                invitee.id());
        assertThat(invitations).hasSize(2);
        assertThat(invitations)
                .filteredOn(row -> !invitationId.equals(row.get("id")))
                .singleElement()
                .satisfies(row -> assertThat(row).containsEntry("status", "SENT"));
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /** Holds the invitation row, queues {@code first} then {@code second} behind it, and returns their answers. */
    private List<String> queuedOnInvitation(Long invitationId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "invitation " + invitationId,
                () -> jdbcTemplate.queryForObject(
                        "select id from invitation where id = ? for update", Long.class, invitationId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String accept(Long invitationId) {
        return typename(invitee, "acceptInvitation(input: { invitationId: \"%d\" })".formatted(invitationId));
    }

    private String decline(Long invitationId) {
        return typename(invitee, "declineInvitation(invitationId: \"%d\")".formatted(invitationId));
    }

    private String revoke(Long invitationId) {
        return typename(admin, "revokeInvitation(invitationId: \"%d\")".formatted(invitationId));
    }

    private String resend(Long invitationId) {
        return typename(admin, "resendInvitation(invitationId: \"%d\")".formatted(invitationId));
    }

    /** The {@code sendInvitations} call that invites the invitee to the league. */
    private String sendInvitationsCall(Long leagueId) {
        return "sendInvitations(input: { owner: { leagueId: \"%d\" }, recipients: [{ userId: \"%d\" }] })"
                .formatted(leagueId, invitee.id());
    }

    /** Runs {@code call} as a mutation and returns its {@code __typename}; fails on a top-level error. */
    private static String typename(Caller caller, String call) {
        String field = call.substring(0, call.indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    private Long newLeague(String name) {
        return Long.parseLong(leagues.createLeague(leagues.createOrganization(name + " Org"), name, "UNLISTED"));
    }

    /** Sends one invitation to the invitee through GraphQL and returns its id. */
    private Long sendInvitation(Long leagueId) {
        return Long.parseLong(admin.tester()
                .document("mutation { " + sendInvitationsCall(leagueId)
                        + " { ... on SendInvitationsResponse { invitations { id } } } }")
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    /** The invitation's lifecycle columns; never the token. */
    private Map<String, Object> invitation(Long invitationId) {
        return jdbcTemplate.queryForMap(
                "select status, accepted_by_user_id, expires_at from invitation where id = ?", invitationId);
    }

    /** The invitation is {@code ACCEPTED} by the invitee, who has exactly one active membership of the league. */
    private void assertAcceptedByInvitee(Long invitationId, Long leagueId) {
        assertThat(invitation(invitationId))
                .containsEntry("status", "ACCEPTED")
                .containsEntry("accepted_by_user_id", invitee.id());
        assertThat(activeMemberships(leagueId)).isOne();
    }

    private int activeMemberships(Long leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_membership where league_id = ? and user_id = ? and departed_at is null",
                Integer.class,
                leagueId,
                invitee.id());
    }

    /** The invitee's memberships of the league, departed or not. */
    private int memberships(Long leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_membership where league_id = ? and user_id = ?",
                Integer.class,
                leagueId,
                invitee.id());
    }

    private void awaitEventPublicationsCompleted() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from event_publication where completion_date is null", Long.class)
                        == 0L);
    }

    private Caller provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return new Caller(tester, getCurrentUserId(tester));
    }

    private record Caller(HttpGraphQlTester tester, Long id) {}
}
