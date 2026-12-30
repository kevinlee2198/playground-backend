package com.wilton.playground.integration;

import static com.wilton.playground.integration.MemberTestFixtures.answer;
import static com.wilton.playground.integration.MemberTestFixtures.changeRole;
import static com.wilton.playground.integration.MemberTestFixtures.leave;
import static com.wilton.playground.integration.MemberTestFixtures.memberId;
import static com.wilton.playground.integration.MemberTestFixtures.remove;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class MemberChangesIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CHANGED = "ChangeMemberRoleResponse";
    private static final String REMOVED = "RemoveMemberResponse";

    private enum Kind {
        LEAGUE("leagueId", MemberTestFixtures.LEAGUE),
        GROUP("groupId", MemberTestFixtures.GROUP);

        private final String refField;
        private final String query;

        Kind(String refField, String query) {
            this.refField = refField;
            this.query = query;
        }
    }

    private Account founder;
    private Account member;
    private Account peer;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void people() {
        founder = account("chg-founder");
        member = account("chg-member");
        peer = account("chg-peer");
        stranger = account("chg-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
    }

    @Test
    void anAdministratorOfALeague_makesAScorekeeper_andTakesItBack() {
        String league = withTwoMembers(Kind.LEAGUE);
        String memberId = idOf(Kind.LEAGUE, league, member);

        assertThat(mutation(
                        founder,
                        changeRole(memberId, "SCOREKEEPER"),
                        "... on ChangeMemberRoleResponse { member { id role person { user { id } } } }"))
                .extracting("member")
                .hasToString("{id=%s, role=SCOREKEEPER, person={user={id=%d}}}".formatted(memberId, member.id()));
        assertThat(role(league, member)).isEqualTo("SCOREKEEPER");
        assertThat(answer(founder.tester(), changeRole(memberId, "SCOREKEEPER")))
                .as("already so")
                .isEqualTo(CHANGED);

        assertThat(answer(founder.tester(), changeRole(memberId, "MEMBER"))).isEqualTo(CHANGED);
        assertThat(role(league, member)).isEqualTo("MEMBER");
    }

    @Test
    void aScorekeeper_mayDoInALeagueWhatAMemberMay() {
        String league = withTwoMembers(Kind.LEAGUE);
        leagues.changeRole(league, member.id(), "SCOREKEEPER");
        String peerId = idOf(Kind.LEAGUE, league, peer);

        assertThat(memberId(member.tester(), MemberTestFixtures.LEAGUE, league, peer.id()))
                .isEqualTo(peerId);
        assertThat(answer(member.tester(), "updateLeague(input: { leagueId: %s, name: \"Mine\" })".formatted(league)))
                .isEqualTo(REFUSED);
        assertThat(answer(member.tester(), remove(peerId))).isEqualTo(REFUSED);
        assertThat(answer(member.tester(), changeRole(peerId, "SCOREKEEPER"))).isEqualTo(REFUSED);
        assertThat(answer(member.tester(), leave("leagueId", league))).isEqualTo("LeaveCommunityResponse");
    }

    @Test
    void aGroupAndAnOrganization_haveNoScorekeeper() {
        String group = withTwoMembers(Kind.GROUP);
        assertThat(answer(founder.tester(), changeRole(idOf(Kind.GROUP, group, member), "SCOREKEEPER")))
                .isEqualTo(REFUSED);
        assertThat(role(group, member)).isEqualTo("MEMBER");
        assertThat(answer(founder.tester(), changeRole(idOf(Kind.GROUP, group, member), "ADMIN")))
                .isEqualTo(CHANGED);

        String organization = leagues.createOrganization("Metro");
        leagues.addOrgAdmin(organization, member.id());
        String memberId = memberId(founder.tester(), MemberTestFixtures.ORGANIZATION, organization, member.id());
        for (String role : List.of("SCOREKEEPER", "MEMBER")) {
            assertThat(answer(founder.tester(), changeRole(memberId, role))).isEqualTo(REFUSED);
        }
        assertThat(role(organization, member)).isEqualTo("ADMIN");
        assertThat(answer(founder.tester(), remove(memberId))).isEqualTo(REMOVED);
    }

    @Test
    void aNameWithoutAnAccount_isListedByIt_butGetsNoOtherRole() {
        String league = withTwoMembers(Kind.LEAGUE);
        Long typedName = jdbcTemplate.queryForObject(
                "insert into person (name, added_by_user_id, source) values ('Sam', ?, 'ORGANIZER') returning id",
                Long.class,
                founder.id());
        String memberId = jdbcTemplate.queryForObject(
                "insert into membership (community_id, person_id, role, joined_at) values (?, ?, 'MEMBER', now())"
                        + " returning id",
                String.class,
                Long.valueOf(league),
                typedName);

        assertThat(answer(founder.tester(), changeRole(memberId, "SCOREKEEPER")))
                .isEqualTo(REFUSED);
        assertThat(founder.tester()
                        .document("""
                                { league(idOrSlug: "%s") { members(filter: { nameContains: "sam" }) { edges { node {
                                  id person { name user { id } }
                                } } } } }
                                """.formatted(league))
                        .execute()
                        .path("league.members.edges[*].node")
                        .entityList(MAP)
                        .get())
                .singleElement()
                .hasToString("{id=%s, person={name=Sam, user=null}}".formatted(memberId));
    }

    @Test
    void anAdministratorWhoBecomesAScorekeeper_isOneNoMore() {
        String league = withTwoMembers(Kind.LEAGUE);
        leagues.changeRole(league, member.id(), "ADMIN");
        String season = "createSeason(input: { requestId: \"%s\", leagueId: %s, name: \"Spring\" })";
        assertThat(answer(member.tester(), season.formatted(UUID.randomUUID(), league)))
                .isEqualTo("CreateSeasonResponse");

        leagues.changeRole(league, member.id(), "SCOREKEEPER");

        assertThat(answer(member.tester(), season.formatted(UUID.randomUUID(), league)))
                .isEqualTo(REFUSED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCOREKEEPER", "MEMBER"})
    void theOnlyAdministrator_staysOne_untilThereIsAnother(String role) {
        String league = withTwoMembers(Kind.LEAGUE);
        String founderId = idOf(Kind.LEAGUE, league, founder);
        assertThat(answer(founder.tester(), changeRole(founderId, role))).isEqualTo(REFUSED);
        assertThat(answer(founder.tester(), remove(founderId))).isEqualTo(REFUSED);
        assertThat(role(league, founder)).isEqualTo("ADMIN");

        leagues.changeRole(league, member.id(), "ADMIN");

        assertThat(answer(founder.tester(), changeRole(founderId, role))).isEqualTo(CHANGED);
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void onlyAnAdministrator_takesOutOrChangesARole(Kind kind) {
        String community = withTwoMembers(kind);
        String peerId = idOf(kind, community, peer);
        Account former = account("chg-former");
        MemberTestFixtures.join(founder.tester(), kind.refField, community, former.tester(), former.id());
        MemberTestFixtures.does(former.tester(), leave(kind.refField, community));

        for (Account caller : List.of(member, former, stranger)) {
            assertThat(answer(caller.tester(), changeRole(peerId, "ADMIN"))).isEqualTo(REFUSED);
            assertThat(answer(caller.tester(), remove(peerId))).isEqualTo(REFUSED);
        }
        assertThat(role(community, peer)).isEqualTo("MEMBER");
        for (String call : List.of(changeRole(peerId, "ADMIN"), remove(peerId), leave(kind.refField, community))) {
            graphQlTester
                    .document("mutation { " + call + " { __typename } }")
                    .execute()
                    .errors()
                    .satisfy(errors -> assertThat(errors).isNotEmpty());
        }
        assertThat(role(community, peer)).isEqualTo("MEMBER");

        assertThat(mutation(founder, remove(peerId), "... on RemoveMemberResponse { memberId }"))
                .containsEntry("memberId", peerId);
        assertThat(membershipRows.howItEnded(Long.valueOf(community), peer.id()))
                .isEqualTo("REMOVED");
    }

    @Test
    void whoRunsTheOrganization_changesTheMembersOfItsLeagues_withoutBeingOne() {
        String organization = leagues.createOrganization("Metro");
        String league = leagues.createLeague(organization, "Inside", "UNLISTED");
        leagues.addMember(league, member.tester(), member.id());
        leagues.addOrgAdmin(organization, stranger.id());
        String memberId = idOf(Kind.LEAGUE, league, member);

        assertThat(answer(stranger.tester(), changeRole(memberId, "SCOREKEEPER")))
                .isEqualTo(CHANGED);
        assertThat(answer(stranger.tester(), remove(idOf(Kind.LEAGUE, league, founder))))
                .as("the league's only administrator, whom the organization stands behind")
                .isEqualTo(REMOVED);
        assertThat(answer(stranger.tester(), remove(memberId))).isEqualTo(REMOVED);
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void whoIsOutAlready_cannotBeTakenOutOrLeaveAgain_andComesBackWithAnInvitation(Kind kind) {
        String community = withTwoMembers(kind);
        String memberId = idOf(kind, community, member);
        assertThat(mutation(member, leave(kind.refField, community), "... on LeaveCommunityResponse { communityId }"))
                .containsEntry("communityId", community);

        assertThat(answer(member.tester(), leave(kind.refField, community))).isEqualTo(REFUSED);
        assertThat(answer(founder.tester(), remove(memberId))).isEqualTo(REFUSED);
        assertThat(answer(founder.tester(), changeRole(memberId, "ADMIN"))).isEqualTo(REFUSED);

        MemberTestFixtures.join(founder.tester(), kind.refField, community, member.tester(), member.id());
        assertThat(idOf(kind, community, member)).isNotEqualTo(memberId);
    }

    @Test
    void leavingSomethingOfAnotherKind_isRefused() {
        String league = withTwoMembers(Kind.LEAGUE);

        assertThat(answer(member.tester(), leave("groupId", league))).isEqualTo(REFUSED);
        assertThat(answer(member.tester(), leave("organizationId", league))).isEqualTo(REFUSED);
        assertThat(role(league, member)).isEqualTo("MEMBER");
    }

    private String withTwoMembers(Kind kind) {
        String community =
                switch (kind) {
                    case LEAGUE -> leagues.createLeague(null, "Hoops", "PUBLIC");
                    case GROUP -> groups.createGroup("Pickup");
                };
        for (Account account : List.of(member, peer)) {
            MemberTestFixtures.join(founder.tester(), kind.refField, community, account.tester(), account.id());
        }
        return community;
    }

    private String idOf(Kind kind, String community, Account account) {
        return memberId(founder.tester(), kind.query, community, account.id());
    }

    private String role(String community, Account account) {
        return jdbcTemplate.queryForObject(
                "select m.role from membership m join person p on p.id = m.person_id"
                        + " where m.community_id = ? and p.user_id = ? and m.ended_at is null",
                String.class,
                Long.valueOf(community),
                account.id());
    }
}
