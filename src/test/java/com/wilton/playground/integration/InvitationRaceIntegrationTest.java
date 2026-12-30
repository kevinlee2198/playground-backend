package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InvitationRaceIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String ACCEPTED = "AcceptInvitationResponse";
    private static final String JOINED = "JoinByLinkResponse";

    private Account founder;
    private Account secondAdmin;
    private Account person;
    private Account other;
    private LeagueTestFixtures leagues;
    private String league;

    @BeforeEach
    void aLeagueOfTwoAdministrators() {
        founder = account("race-founder");
        secondAdmin = account("race-admin");
        person = account("race-person");
        other = account("race-other");
        leagues = new LeagueTestFixtures(founder.tester());
        league = leagues.createLeague(null, "Hoops", "UNLISTED");
        leagues.addMember(league, secondAdmin.tester(), secondAdmin.id());
        leagues.changeRole(league, secondAdmin.id(), "ADMIN");
    }

    @Test
    void takenBackFirst_thenAccepted_isRefused_andNobodyIsIn() throws Exception {
        String invitation = invited();

        assertThat(inOrder(call(founder, revoking(invitation)), call(person, MemberTestFixtures.accept(invitation))))
                .containsExactly("RevokeInvitationResponse", REFUSED);

        assertThat(statusOf(invitation)).isEqualTo("REVOKED");
        assertThat(rowsOf(person)).isZero();
    }

    @Test
    void acceptedFirst_thenTakenBack_isRefused_andTheyAreIn() throws Exception {
        String invitation = invited();

        assertThat(inOrder(call(person, MemberTestFixtures.accept(invitation)), call(founder, revoking(invitation))))
                .containsExactly(ACCEPTED, REFUSED);

        assertThat(statusOf(invitation)).isEqualTo("ACCEPTED");
        assertThat(rowsOf(person)).isOne();
    }

    @Test
    void acceptedTwiceAtOnce_bothSucceed_andTheyAreInOnce() throws Exception {
        String accept = MemberTestFixtures.accept(invited());

        assertThat(inOrder(call(person, accept), call(person, accept))).containsExactly(ACCEPTED, ACCEPTED);

        assertThat(rowsOf(person)).isOne();
    }

    @Test
    void acceptedAndJoinedByTheLinkAtOnce_theyAreInOnce() throws Exception {
        String invitation = invited();
        String token = shared();

        assertThat(inOrder(
                        call(person, MemberTestFixtures.joinByLink(token)),
                        call(person, MemberTestFixtures.accept(invitation))))
                .containsExactly(JOINED, ACCEPTED);

        assertThat(rowsOf(person)).isOne();
        assertThat(statusOf(invitation)).isEqualTo("ACCEPTED");
    }

    @Test
    void twoPeopleJoinByOneLinkAtOnce_bothAreIn() throws Exception {
        String join = MemberTestFixtures.joinByLink(shared());

        assertThat(inOrder(call(person, join), call(other, join))).containsExactly(JOINED, JOINED);

        assertThat(List.of(rowsOf(person), rowsOf(other))).containsExactly(1, 1);
    }

    @Test
    void onePersonJoinsTwiceAtOnce_bothSucceed_andTheyAreInOnce() throws Exception {
        String join = MemberTestFixtures.joinByLink(shared());

        assertThat(inOrder(call(person, join), call(person, join))).containsExactly(JOINED, JOINED);

        assertThat(rowsOf(person)).isOne();
    }

    @Test
    void theLinkIsEndedFirst_whoOpenedItBefore_isRefused() throws Exception {
        String join = MemberTestFixtures.joinByLink(shared());
        String link = jdbcTemplate.queryForObject(
                "select id from invite_link where community_id = ?", String.class, Long.valueOf(league));

        assertThat(inOrder(call(founder, "revokeInviteLink(linkId: \"%s\")".formatted(link)), call(person, join)))
                .containsExactly("RevokeInviteLinkResponse", REFUSED);

        assertThat(rowsOf(person)).isZero();
    }

    @Test
    void removedFirst_whoPressesJoinAtTheSameTime_staysOut() throws Exception {
        String join = MemberTestFixtures.joinByLink(shared());
        MemberTestFixtures.does(person.tester(), join);
        String remove = MemberTestFixtures.remove(leagues.memberId(league, person.id()));

        assertThat(inOrder(call(founder, remove), call(person, join))).containsExactly("RemoveMemberResponse", REFUSED);

        assertThat(membershipRows.active(Long.valueOf(league), person.id())).isZero();
    }

    @Test
    void twoAdministratorsShareAtOnce_thereIsOneLink() throws Exception {
        String share = "shareInviteLink(in: { leagueId: \"%s\" })".formatted(league);

        assertThat(inOrder(call(founder, share), call(secondAdmin, share)))
                .containsOnly("ShareInviteLinkResponse")
                .hasSize(2);

        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invite_link where community_id = ?", Long.class, Long.valueOf(league)))
                .isOne();
    }

    @Test
    void twoAdministratorsInviteTheSamePersonAtOnce_theyHaveOneInvitation() throws Exception {
        String invite = "inviteMembers(in: { leagueId: \"%s\" }, userIds: [\"%d\"])".formatted(league, person.id());

        assertThat(inOrder(call(founder, invite), call(secondAdmin, invite)))
                .containsOnly("InviteMembersResponse")
                .hasSize(2);

        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invitation where community_id = ? and invitee_user_id = ?",
                        Long.class,
                        Long.valueOf(league),
                        person.id()))
                .isOne();
    }

    private List<String> inOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(league))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private static Callable<String> call(Account caller, String call) {
        return () -> MemberTestFixtures.answer(caller.tester(), call);
    }

    private static String revoking(String invitation) {
        return "revokeInvitation(invitationId: \"%s\")".formatted(invitation);
    }

    private String invited() {
        return MemberTestFixtures.invite(founder.tester(), "leagueId", league, person.id());
    }

    private String shared() {
        return leagues.shareInviteLink("leagueId", league);
    }

    private int rowsOf(Account account) {
        return membershipRows.all(Long.valueOf(league), account.id());
    }

    private String statusOf(String invitation) {
        return jdbcTemplate.queryForObject(
                "select status from invitation where id = ?", String.class, Long.valueOf(invitation));
    }
}
