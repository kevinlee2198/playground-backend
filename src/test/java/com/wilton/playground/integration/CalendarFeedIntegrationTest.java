package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * {@code League.calendarFeed} / {@code Group.calendarFeed} through real Cerbos: readability comes only from
 * league roles via {@code readableLeagueIds}. No mocks.
 */
class CalendarFeedIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private IcalFeedTokenCodec codec;

    @Autowired
    private UserIcalTokenService userIcalTokenService;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;

    @BeforeEach
    void setUpUsers() {
        admin = authenticatedTester("feed-admin");
        provisionUser(admin);
        member = authenticatedTester("feed-member");
        provisionUser(member);
        stranger = authenticatedTester("feed-stranger");
        provisionUser(stranger);
        fixtures = new LeagueTestFixtures(admin);
    }

    @Test
    void publicLeague_tokenlessEvenForMember() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueId = fixtures.createLeague(orgId, "Feed League", "PUBLIC");
        addLeagueMember(leagueId, getCurrentUserId(member));
        String expected = API_BASE_URL + "/ical/league/" + orgSlug(leagueId) + "/" + leagueSlug(leagueId) + ".ics";

        for (HttpGraphQlTester viewer : List.of(member, stranger)) {
            GraphQlTester.Response response = calendarFeed(viewer, leagueId);
            response.path("league.calendarFeed.url").entity(String.class).isEqualTo(expected);
            response.path("league.calendarFeed.isPersonal")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    @Test
    void publicLeague_anonymous_getsTheSameTokenlessUrl() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueId = fixtures.createLeague(orgId, "Feed League", "PUBLIC");
        String signedIn = calendarFeed(stranger, leagueId)
                .path("league.calendarFeed.url")
                .entity(String.class)
                .get();

        GraphQlTester.Response anonymous = calendarFeed(graphQlTester, leagueId);

        anonymous.path("league.calendarFeed.url").entity(String.class).isEqualTo(signedIn);
        anonymous.path("league.calendarFeed.isPersonal").entity(Boolean.class).isEqualTo(false);
        assertThat(signedIn).doesNotContain("token=");
    }

    @Test
    void unlistedLeague_personalForMember_nullForStranger() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueId = fixtures.createLeague(orgId, "Feed League", "UNLISTED");
        Long memberId = getCurrentUserId(member);
        addLeagueMember(leagueId, memberId);
        String prefix = API_BASE_URL + "/ical/league/" + orgSlug(leagueId) + "/" + leagueSlug(leagueId)
                + ".ics?token=v1." + memberId + ".";

        GraphQlTester.Response asMember = calendarFeed(member, leagueId);

        String url =
                asMember.path("league.calendarFeed.url").entity(String.class).get();
        assertThat(url).startsWith(prefix);
        asMember.path("league.calendarFeed.isPersonal").entity(Boolean.class).isEqualTo(true);
        String icalToken = userIcalTokenService.findIcalToken(memberId).orElseThrow();
        assertThat(codec.verify(tokenOf(url), memberId, OwnerType.LEAGUE, Long.valueOf(leagueId), icalToken))
                .isTrue();

        // A non-reader never reaches the League object (C4), so its calendarFeed cannot be selected.
        calendarFeed(stranger, leagueId).path("league").valueIsNull();
    }

    @Test
    void unlistedLeague_orgAdminWithoutMembership_getsPersonalUrl() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueId = fixtures.createLeague(orgId, "Feed League", "UNLISTED");
        HttpGraphQlTester orgAdmin = authenticatedTester("feed-org-admin");
        provisionUser(orgAdmin);
        Long orgAdminId = getCurrentUserId(orgAdmin);
        fixtures.addOrgAdmin(orgId, orgAdminId);

        GraphQlTester.Response response = calendarFeed(orgAdmin, leagueId);

        response.path("league.viewerMembership").valueIsNull();
        response.path("league.calendarFeed.url")
                .entity(String.class)
                .satisfies(url -> assertThat(url).contains(".ics?token=v1." + orgAdminId + "."));
        response.path("league.calendarFeed.isPersonal").entity(Boolean.class).isEqualTo(true);
    }

    @Test
    void group_personalForMember() {
        String groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "Feed Hoops", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id slug } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        Long memberId = getCurrentUserId(member);
        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");

        GraphQlTester.Response response = member.document("""
                        query { myGroups(first: 10) { edges { node { id slug calendarFeed { url isPersonal } } } } }
                        """).execute();

        String slug = response.path("myGroups.edges[0].node.slug")
                .entity(String.class)
                .get();
        String url = response.path("myGroups.edges[0].node.calendarFeed.url")
                .entity(String.class)
                .get();
        assertThat(url).startsWith(API_BASE_URL + "/ical/group/" + slug + ".ics?token=v1." + memberId + ".");
        response.path("myGroups.edges[0].node.calendarFeed.isPersonal")
                .entity(Boolean.class)
                .isEqualTo(true);
        String icalToken = userIcalTokenService.findIcalToken(memberId).orElseThrow();
        assertThat(codec.verify(tokenOf(url), memberId, OwnerType.GROUP, Long.valueOf(groupId), icalToken))
                .isTrue();
    }

    @Test
    void personalUrl_differsPerViewer_andPerOwner() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueA = fixtures.createLeague(orgId, "Feed League A", "UNLISTED");
        String leagueB = fixtures.createLeague(orgId, "Feed League B", "UNLISTED");
        HttpGraphQlTester member2 = authenticatedTester("feed-member-2");
        provisionUser(member2);
        Map<HttpGraphQlTester, Long> viewers =
                Map.of(member, getCurrentUserId(member), member2, getCurrentUserId(member2));
        viewers.forEach((viewer, userId) -> {
            addLeagueMember(leagueA, userId);
            addLeagueMember(leagueB, userId);
        });

        List<String> tokens = viewers.entrySet().stream()
                .flatMap(viewer -> List.of(leagueA, leagueB).stream().map(leagueId -> {
                    String token = tokenOf(calendarFeed(viewer.getKey(), leagueId)
                            .path("league.calendarFeed.url")
                            .entity(String.class)
                            .get());
                    assertThat(token).startsWith("v1." + viewer.getValue() + ".");
                    return token;
                }))
                .toList();

        assertThat(tokens).hasSize(4).doesNotHaveDuplicates();
    }

    @Test
    void visibilityFlip_movesMemberBetweenTokenlessAndPersonalUrls() {
        String orgId = fixtures.createOrganization("Feed Org");
        String leagueId = fixtures.createLeague(orgId, "Feed League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Home"),
                fixtures.createTeam(seasonId, "Away"),
                "PUBLIC");
        addLeagueMember(leagueId, getCurrentUserId(member));
        String unknownSlugPath = "/ical/league/" + orgSlug(leagueId) + "/no-such-league.ics";
        calendarFeed(member, leagueId)
                .path("league.calendarFeed.isPersonal")
                .entity(Boolean.class)
                .isEqualTo(false);
        String tokenlessPath = leagueFeedPath(member, leagueId);
        assertThat(http("GET", tokenlessPath).body()).contains("BEGIN:VEVENT");

        setLeagueVisibility(leagueId, "UNLISTED");

        calendarFeed(member, leagueId)
                .path("league.calendarFeed.isPersonal")
                .entity(Boolean.class)
                .isEqualTo(true);
        assertSameAsUnknownFeed(http("GET", unknownSlugPath), http("GET", tokenlessPath));
        String personalPath = leagueFeedPath(member, leagueId);
        assertThat(personalPath).contains("?token=");
        assertThat(http("GET", personalPath).body()).contains("BEGIN:VEVENT");

        // Intended: a personal URL is a valid credential for a reader of a PUBLIC league too, so a
        // subscription issued while UNLISTED keeps working after the league goes back to PUBLIC.
        setLeagueVisibility(leagueId, "PUBLIC");

        assertThat(http("GET", personalPath).body()).contains("BEGIN:VEVENT");
    }

    private void setLeagueVisibility(String leagueId, String visibility) {
        admin.document("""
                        mutation { updateLeague(input: { leagueId: "%s", visibility: %s }) {
                          __typename
                        } }
                        """.formatted(leagueId, visibility))
                .execute()
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("UpdateLeagueResponse");
    }

    private GraphQlTester.Response calendarFeed(GraphQlTester viewer, String leagueId) {
        return viewer.document("""
                        query { league(idOrSlug: "%s") {
                          viewerMembership { role }
                          calendarFeed { url isPersonal }
                        } }
                        """.formatted(leagueId)).execute();
    }

    private void addLeagueMember(String leagueId, Long userId) {
        admin.document("""
                        mutation { addLeagueMember(input: { leagueId: "%s", recipient: { userId: "%d" } }) {
                          __typename
                        } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("AddLeagueMemberResponse");
    }

    private String leagueSlug(String leagueId) {
        return admin.document("query { league(idOrSlug: \"%s\") { slug } }".formatted(leagueId))
                .execute()
                .path("league.slug")
                .entity(String.class)
                .get();
    }

    private String orgSlug(String leagueId) {
        return admin.document("query { league(idOrSlug: \"%s\") { organization { slug } } }".formatted(leagueId))
                .execute()
                .path("league.organization.slug")
                .entity(String.class)
                .get();
    }

    private static String tokenOf(String url) {
        return url.substring(url.indexOf("?token=") + "?token=".length());
    }
}
