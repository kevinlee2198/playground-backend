package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.shared.service.InviteLinkService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.GraphQlTester;

@ExtendWith(OutputCaptureExtension.class)
class InviteLinksIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String WRONG_TOKEN = "no-such-link";
    private static final String OWN_CODE = "com.wilton.playground";

    @Autowired
    private LoggingSystem loggingSystem;

    @Autowired
    private InviteLinkService inviteLinkService;

    private Account founder;
    private Account person;
    private Account member;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;
    private String league;

    enum Broken {
        REVOKED,
        EXPIRED,
        ARCHIVED,
        THE_VIEWER_WAS_REMOVED
    }

    @BeforeEach
    void aLeagueOfTwo() {
        founder = account("link-founder");
        person = account("link-person");
        member = account("link-member");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
        league = leagues.createLeague(null, "Hoops", "UNLISTED");
        leagues.addMember(league, member.tester(), member.id());
    }

    @ParameterizedTest
    @CsvSource({"PUBLIC, true", "UNLISTED, false"})
    void theLinkOfALeague_showsAVisitorWhereItLeads(String visibility, boolean namesArePublic) {
        String id = leagues.createLeague(null, "Open Hoops", visibility);

        assertThat(page(graphQlTester, leagues.shareInviteLink("leagueId", id)))
                .isEqualTo(Map.of(
                        "community",
                        Map.of("id", id, "kind", "LEAGUE", "name", "Open Hoops"),
                        "sport",
                        "BASKETBALL",
                        "namesArePublic",
                        namesArePublic,
                        "viewerIsIn",
                        false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"leagueId", "groupId"})
    void whoIsInAlready_isToldSo_andNobodyElseIs(String place) {
        String id = "leagueId".equals(place) ? league : groups.createGroup("Pickup");
        String token = leagues.shareInviteLink(place, id);
        assertThat(page(person.tester(), token)).containsEntry("viewerIsIn", false);

        does(person, MemberTestFixtures.joinByLink(token));

        assertThat(page(person.tester(), token)).containsEntry("viewerIsIn", true);
        assertThat(page(founder.tester(), token)).containsEntry("viewerIsIn", true);
        assertThat(page(graphQlTester, token)).containsEntry("viewerIsIn", false);

        does(person, MemberTestFixtures.leave(place, id));
        assertThat(page(person.tester(), token)).containsEntry("viewerIsIn", false);
    }

    @Test
    void theLinkOfAGroup_showsAVisitorWhereItLeads() {
        String id = groups.createGroup("Pickup");

        assertThat(page(graphQlTester, leagues.shareInviteLink("groupId", id)))
                .containsEntry("community", Map.of("id", id, "kind", "GROUP", "name", "Pickup"))
                .containsEntry("namesArePublic", false);
    }

    @Test
    void whoJoinsByALink_isAMember_andJoiningAgainChangesNothing() {
        String token = shared();

        for (int time = 0; time < 2; time++) {
            assertThat(mutation(
                                    person,
                                    MemberTestFixtures.joinByLink(token),
                                    "... on JoinByLinkResponse { community { id viewerMember { role } } }")
                            .get("community"))
                    .isEqualTo(Map.of("id", league, "viewerMember", Map.of("role", "MEMBER")));
        }
        assertThat(typename(founder, MemberTestFixtures.joinByLink(token))).isEqualTo("JoinByLinkResponse");

        assertThat(membershipRows.all(Long.valueOf(league), person.id())).isOne();
        founder.tester()
                .document("{ league(idOrSlug: \"%s\") { viewerMember { role } } }".formatted(league))
                .execute()
                .path("league.viewerMember.role")
                .entity(String.class)
                .isEqualTo("ADMIN");
    }

    @ParameterizedTest
    @EnumSource
    void aLinkThatDoesNotWork_isAnsweredLikeAWrongOne(Broken how) {
        String token = shared();
        switch (how) {
            case REVOKED -> does(founder, revoking(linkId()));
            case EXPIRED -> endsAt(Instant.now().minusSeconds(1));
            case ARCHIVED -> does(founder, "archiveLeague(leagueId: %s)".formatted(league));
            case THE_VIEWER_WAS_REMOVED -> {
                does(person, MemberTestFixtures.joinByLink(token));
                leagues.removeMember(league, person.id());
            }
        }

        assertThat(joinAnswer(person, token))
                .isEqualTo(joinAnswer(person, WRONG_TOKEN))
                .containsEntry("__typename", REFUSED);
        assertThat(page(person.tester(), token)).isNull();
        assertThat(page(person.tester(), WRONG_TOKEN)).isNull();
        assertThat(membershipRows.active(Long.valueOf(league), person.id())).isZero();
    }

    @Test
    void whoWasRemoved_canUseTheLinkAgain_onceTheyWereInvitedBackAndLeftByThemselves() {
        String token = shared();
        does(person, MemberTestFixtures.joinByLink(token));
        leagues.removeMember(league, person.id());
        leagues.addMember(league, person.tester(), person.id());
        does(person, MemberTestFixtures.leave("leagueId", league));

        assertThat(page(person.tester(), token)).isNotNull();
        does(person, MemberTestFixtures.joinByLink(token));

        assertThat(membershipRows.active(Long.valueOf(league), person.id())).isOne();
    }

    @Test
    void whetherSomebodyWasRemoved_isDecidedByWhatEndedLast_notByWhenTheyJoined() {
        String token = shared();
        does(person, MemberTestFixtures.joinByLink(token));
        leagues.removeMember(league, person.id());
        leagues.addMember(league, person.tester(), person.id());
        does(person, MemberTestFixtures.leave("leagueId", league));
        jdbcTemplate.update(
                "update membership set joined_at = ? where community_id = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(1))),
                Long.valueOf(league));

        does(person, MemberTestFixtures.joinByLink(token));

        assertThat(membershipRows.active(Long.valueOf(league), person.id())).isOne();
    }

    @Test
    void aRemoval_countsOnlyWhereItHappened() {
        leagues.removeMember(league, member.id());
        String group = groups.createGroup("Pickup");

        does(member, MemberTestFixtures.joinByLink(leagues.shareInviteLink("groupId", group)));

        assertThat(membershipRows.active(Long.valueOf(group), member.id())).isOne();
    }

    @Test
    void sharingAgain_givesTheSameLink_goodForLonger() {
        String token = shared();
        endsAt(Instant.now().plus(Duration.ofDays(2)));

        assertThat(shared().equals(token)).as("the same address").isTrue();
        assertThat(linksOf(league))
                .singleElement()
                .satisfies(link -> assertThat(((Timestamp) link.get("expires_at")).toInstant())
                        .isAfter(Instant.now().plus(Duration.ofDays(29))));
    }

    @Test
    void afterALinkWasEnded_theNextOneIsAnother() {
        String ended = shared();
        does(founder, revoking(linkId()));

        String next = shared();

        assertThat(next.equals(ended)).as("the same address again").isFalse();
        assertThat(typename(person, MemberTestFixtures.joinByLink(ended))).isEqualTo(REFUSED);
        does(person, MemberTestFixtures.joinByLink(next));
    }

    @Test
    void onlyAdministrators_seeAndEndTheLink() {
        shared();
        String link = linkId();

        for (Account other : List.of(member, person)) {
            assertThat(linkSeenBy(other.tester())).isNull();
            assertThat(mutation(other, revoking(link), "... on Error { message }"))
                    .isEqualTo(mutation(other, revoking("999999999"), "... on Error { message }"))
                    .containsEntry("__typename", REFUSED);
        }
        assertThat(linkSeenBy(founder.tester())).isEqualTo(link);

        does(founder, revoking(link));
        does(founder, revoking(link));
        assertThat(linkSeenBy(founder.tester())).isNull();
    }

    @Test
    void anOrganization_hasNoLink() {
        String organization = leagues.createOrganization("Metro");

        assertThat(typename(founder, sharing("organizationId", organization))).isEqualTo(REFUSED);
        assertThat(linksOf(organization)).isEmpty();
    }

    @Test
    void aClosedLeague_hasNoLinkToShare() {
        does(founder, "archiveLeague(leagueId: %s)".formatted(league));

        assertThat(typename(founder, sharing("leagueId", league))).isEqualTo(REFUSED);
        assertThat(linksOf(league)).isEmpty();
    }

    @Test
    void whoSharedTheLink_isTold_andSeesNoNameInABlock() {
        awaitEventPublicationsDrained();
        clearNotifications();
        does(person, MemberTestFixtures.joinByLink(shared()));
        awaitEventPublicationsDrained();

        assertThat(joinedNotifications(founder)).singleElement().satisfies(told -> {
            assertThat(told.get("community")).isEqualTo(Map.of("id", league, "kind", "LEAGUE", "name", "Hoops"));
            assertThat(told.get("person"))
                    .extracting("user")
                    .isEqualTo(Map.of("id", person.id().toString()));
        });
        assertThat(joinedNotifications(member)).isEmpty();

        block(person, founder);
        assertThat(joinedNotifications(founder))
                .singleElement()
                .extracting("person")
                .hasToString("{name=null, user=null}");
    }

    @Test
    void whoSharedTheLink_isNotTold_onceTheyNoLongerRunTheLeague() {
        String token = shared();
        leagues.changeRole(league, member.id(), "ADMIN");
        MemberTestFixtures.does(
                member.tester(), MemberTestFixtures.changeRole(leagues.memberId(league, founder.id()), "MEMBER"));
        awaitEventPublicationsDrained();
        clearNotifications();

        does(person, MemberTestFixtures.joinByLink(token));
        awaitEventPublicationsDrained();

        assertThat(joinedNotifications(founder)).isEmpty();
        assertThat(joinedNotifications(member)).isEmpty();
    }

    @Test
    void whatGoesIntoTheAddress_isInNoLogLineAndNoRefusal(CapturedOutput output) {
        loggingSystem.setLogLevel(OWN_CODE, LogLevel.TRACE);
        try {
            String token = shared();
            page(graphQlTester, token);
            does(person, MemberTestFixtures.joinByLink(token));
            leagues.removeMember(league, person.id());
            Map<String, Object> refused = joinAnswer(person, token);
            does(founder, revoking(linkId()));
            joinAnswer(member, token);
            awaitEventPublicationsDrained();

            assertThat(output.getAll()).as("the log was captured").contains("joined community " + league);
            assertThat(output.getAll().contains(token)).as("in the log").isFalse();
            assertThat(refused.toString().contains(token)).as("in the refusal").isFalse();
        } finally {
            loggingSystem.setLogLevel(OWN_CODE, null);
        }
    }

    @Test
    void whatGoesIntoTheAddress_isInNoExceptionAndNoNotification() {
        String token = shared();
        does(person, MemberTestFixtures.joinByLink(token));
        leagues.removeMember(league, person.id());
        awaitEventPublicationsDrained();

        Throwable refusal =
                catchThrowable(() -> inviteLinkService.join(token, false, TestConstants.principal(person.id())));

        assertThat(refusal).isInstanceOfSatisfying(ResourceNotFoundException.class, refused -> {
            assertThat(refused.toString().contains(token)).as("in the message").isFalse();
            assertThat(token.equals(refused.getFieldValue())).as("as the value").isFalse();
        });
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where position(? in token_map::text) > 0",
                        Integer.class,
                        token))
                .isZero();
    }

    private String shared() {
        return leagues.shareInviteLink("leagueId", league);
    }

    private static String sharing(String ref, String id) {
        return "shareInviteLink(in: { %s: \"%s\" })".formatted(ref, id);
    }

    private static String revoking(String link) {
        return "revokeInviteLink(linkId: \"%s\")".formatted(link);
    }

    private static Map<String, Object> joinAnswer(Account caller, String token) {
        return mutation(caller, MemberTestFixtures.joinByLink(token), "... on Error { message }");
    }

    private static String typename(Account caller, String call) {
        return MemberTestFixtures.answer(caller.tester(), call);
    }

    private static void does(Account caller, String call) {
        MemberTestFixtures.does(caller.tester(), call);
    }

    private static Map<String, Object> page(GraphQlTester viewer, String token) {
        Map<String, Object> data = viewer.document("""
                        { inviteLink(token: "%s") { community { id kind name } sport namesArePublic viewerIsIn } }
                        """.formatted(token))
                .execute()
                .path("")
                .entity(MAP)
                .get();
        return asMap(data.get("inviteLink"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private String linkSeenBy(GraphQlTester viewer) {
        Map<String, Object> data = viewer.document(
                        "{ league(idOrSlug: \"%s\") { inviteLink { id } } }".formatted(league))
                .execute()
                .path("")
                .entity(MAP)
                .get();
        Map<String, Object> seen = asMap(data.get("league"));
        Map<String, Object> link = seen == null ? null : asMap(seen.get("inviteLink"));
        return link == null ? null : (String) link.get("id");
    }

    private String linkId() {
        return jdbcTemplate.queryForObject(
                "select id from invite_link where community_id = ? order by id desc limit 1",
                String.class,
                Long.valueOf(league));
    }

    private void endsAt(Instant when) {
        jdbcTemplate.update(
                "update invite_link set expires_at = ? where community_id = ?",
                Timestamp.from(when),
                Long.valueOf(league));
    }

    private List<Map<String, Object>> linksOf(String community) {
        return jdbcTemplate.queryForList(
                "select id, expires_at from invite_link where community_id = ?", Long.valueOf(community));
    }

    private void clearNotifications() {
        jdbcTemplate.update("delete from notification");
    }

    private static List<Map<String, Object>> joinedNotifications(Account viewer) {
        return viewer.tester()
                .document("""
                        { notifications(first: 20) { edges { node {
                          ... on MemberJoinedNotification { community { id kind name } person { name user { id } } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[?(@.node.community)].node")
                .entityList(MAP)
                .get();
    }
}
