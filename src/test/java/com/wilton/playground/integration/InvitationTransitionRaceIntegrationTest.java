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
        awaitEventPublicationsCompleted();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where user_id = ? and template = 'INVITATION_ACCEPTED'",
                        Integer.class,
                        admin.id()))
                .isOne();
    }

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

    private String sendInvitationsCall(Long leagueId) {
        return "sendInvitations(input: { owner: { leagueId: \"%d\" }, recipients: [{ userId: \"%d\" }] })"
                .formatted(leagueId, invitee.id());
    }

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

    private Long sendInvitation(Long leagueId) {
        return Long.parseLong(admin.tester()
                .document("mutation { " + sendInvitationsCall(leagueId)
                        + " { ... on SendInvitationsResponse { invitations { id } } } }")
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    private Map<String, Object> invitation(Long invitationId) {
        return jdbcTemplate.queryForMap(
                "select status, accepted_by_user_id, expires_at from invitation where id = ?", invitationId);
    }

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
