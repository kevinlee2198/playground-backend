package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class MembersIntegrationTest extends AbstractFollowIntegrationTest {

    private static final int STATEMENTS_OF_A_MEMBER_LIST = 12;
    private static final int STATEMENTS_OF_A_LIST_OF_MY_OWN = 5;
    private static final String WHO = "id role person { name user { id } }";

    private enum MyList {
        LEAGUES("myLeagues"),
        GROUPS("myGroups"),
        ORGANIZATIONS("myOrganizations");

        private final String query;

        MyList(String query) {
            this.query = query;
        }
    }

    private Account founder;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;
    private String league;

    @BeforeEach
    void aLeagueOfTwo() {
        founder = account("mem-founder");
        member = account("mem-member");
        stranger = account("mem-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
        league = leagues.createLeague(null, "Hoops", "PUBLIC");
        leagues.addMember(league, member.tester(), member.id());
    }

    @Test
    void administratorsComeFirst_thenEverybodyByWhenTheyCame() {
        Account scorekeeper = joined("mem-scorekeeper");
        Account lateAdmin = joined("mem-late-admin");
        Account last = joined("mem-last");
        leagues.changeRole(league, scorekeeper.id(), "SCOREKEEPER");
        leagues.changeRole(league, lateAdmin.id(), "ADMIN");

        assertThat(userIds(members(member.tester(), "")))
                .containsExactly(founder.id(), lateAdmin.id(), member.id(), scorekeeper.id(), last.id());
        assertThat(members(member.tester(), "")
                        .path("league.members.edges[*].node.role")
                        .entityList(String.class)
                        .get())
                .containsExactly("ADMIN", "ADMIN", "MEMBER", "SCOREKEEPER", "MEMBER");
    }

    @Test
    void sixtyMembers_loadPageAfterPage_andOneWhoLeftIsNotAmongThem() {
        leagues.removeMember(league, joined("mem-removed").id());
        fillUpTo(60);
        List<Long> everybody = userIds(members(member.tester(), "first: 100"));
        assertThat(everybody).hasSize(60).doesNotHaveDuplicates().startsWith(founder.id(), member.id());

        List<Long> pageByPage = new ArrayList<>();
        String after = null;
        int pages = 0;
        do {
            GraphQlTester.Response page =
                    members(member.tester(), "first: 25" + (after == null ? "" : ", after: \"" + after + "\""));
            pageByPage.addAll(userIds(page));
            after = page.path("league.members.pageInfo.hasNextPage")
                            .entity(Boolean.class)
                            .get()
                    ? page.path("league.members.pageInfo.endCursor")
                            .entity(String.class)
                            .get()
                    : null;
            pages++;
        } while (after != null);

        assertThat(pages).isEqualTo(3);
        assertThat(pageByPage).isEqualTo(everybody);
    }

    @Test
    void somebodyInABlock_isListedWithoutNameAndAccount_onBothSides() {
        block(member, founder);

        assertThat(edges(member).getFirst().get("node")).extracting("person").hasToString("{name=null, user=null}");
        assertThat(edges(founder).getLast().get("node")).extracting("person").hasToString("{name=null, user=null}");
        assertThat(userIds(members(founder.tester(), ""))).containsExactly(founder.id());
    }

    @Test
    void aCursor_saysNothingAboutWhoThePersonIs() {
        assertThat(edges(member))
                .hasSize(2)
                .allSatisfy(edge -> assertThat(new String(
                                Base64.getDecoder().decode((String) edge.get("cursor")), StandardCharsets.UTF_8))
                        .contains("placeInList", "joinedAt")
                        .doesNotContain("person", "user", "name"));
    }

    @Test
    void somebodyInABlock_isNotFoundByName_onBothSides() {
        block(member, founder);

        assertThat(memberIdsFound(member, nameOf(founder))).isEmpty();
        assertThat(memberIdsFound(founder, nameOf(member))).isEmpty();
        assertThat(memberIdsFound(member, nameOf(member))).hasSize(1);
    }

    @Test
    void aName_isFoundByAPartOfIt_inCapitalOrSmallLetters_andSignsAreTakenAsTheyAre() {
        assertThat(found(member, "EM-Found")).containsExactly(founder.id());
        assertThat(found(member, "  mem-  ")).containsExactly(founder.id(), member.id());
        assertThat(found(member, "%")).isEmpty();
        assertThat(found(member, "stranger")).isEmpty();
    }

    @Test
    void somebodyOnTwoTeamsOfASeason_hasBoth_andIsNotAmongThoseWithoutATeam() {
        String season = leagues.createSeason(league);
        String reds = leagues.createTeam(season, "Reds");
        String blues = leagues.createTeam(season, "Blues");
        String player = leagues.memberId(league, member.id());
        leagues.addPlayerToTeam(reds, player);
        leagues.addPlayerToTeam(blues, player);
        String nextSeason = leagues.createSeason(league, "Autumn");

        assertSoftly(softly -> {
            softly.assertThat(teamsOf(member, season)).containsExactly("Reds", "Blues");
            softly.assertThat(teamsOf(founder, season)).isEmpty();
            softly.assertThat(teamsOf(member, nextSeason)).isEmpty();
            softly.assertThat(withoutTeam(season)).containsExactly(founder.id());
            softly.assertThat(withoutTeam(nextSeason)).containsExactly(founder.id(), member.id());
        });

        leagues.removePlayerFromTeam(reds, player);
        assertThat(teamsOf(member, season)).containsExactly("Blues");
        assertThat(withoutTeam(season)).containsExactly(founder.id());

        leagues.removePlayerFromTeam(blues, player);
        assertThat(teamsOf(member, season)).isEmpty();
        assertThat(withoutTeam(season)).containsExactly(founder.id(), member.id());
    }

    @Test
    void aSeasonOfAnotherLeague_tellsNothingAboutTheTeamsThere() {
        String other = leagues.createLeague(null, "Elsewhere", "UNLISTED");
        leagues.addMember(other, member.tester(), member.id());
        String season = leagues.createSeason(other);
        leagues.addPlayerToTeam(leagues.createTeam(season, "Reds"), leagues.memberId(other, member.id()));

        assertThat(teamsOf(member, season)).isEmpty();
        assertThat(withoutTeam(season)).containsExactly(founder.id(), member.id());
    }

    @Test
    void whoIsNotIn_getsNoList() {
        Account former = joined("mem-former");
        leagues.removeMember(league, former.id());
        String organization = leagues.createOrganization("Metro");
        String group = groups.createGroup("Pickup");

        for (GraphQlTester outsider : List.of(stranger.tester(), former.tester(), graphQlTester)) {
            for (String community : List.of(
                    MemberTestFixtures.LEAGUE.formatted(league),
                    MemberTestFixtures.ORGANIZATION.formatted(organization))) {
                GraphQlTester.Response response = outsider.document(
                                "{ community: %s { viewerMember { id } members { edges { node { id } } } } }"
                                        .formatted(community))
                        .execute();
                response.path("community.members.edges")
                        .entityList(Object.class)
                        .hasSize(0);
                response.path("community.viewerMember").valueIsNull();
            }
        }
        stranger.tester()
                .document("{ group(id: %s) { members { edges { node { id } } } } }".formatted(group))
                .execute()
                .path("group")
                .valueIsNull();
    }

    @Test
    void whoRunsTheOrganization_seesTheMembersOfItsLeagues_withoutBeingOne() {
        String organization = leagues.createOrganization("Metro");
        String inside = leagues.createLeague(organization, "Inside", "UNLISTED");
        leagues.addOrgAdmin(organization, stranger.tester(), stranger.id());

        GraphQlTester.Response response =
                stranger.tester().document("""
                        { league(idOrSlug: "%s") {
                          viewerMember { id }
                          members { edges { node { %s } } }
                          organization { viewerMember { role } members { edges { node { %s } } } }
                        } }
                        """.formatted(inside, WHO, WHO)).execute();

        assertThat(userIds(response)).containsExactly(founder.id());
        response.path("league.viewerMember").valueIsNull();
        response.path("league.organization.viewerMember.role")
                .entity(String.class)
                .isEqualTo("ADMIN");
        response.path("league.organization.members.edges[*].node.person.user.id")
                .entityList(Long.class)
                .containsExactly(founder.id(), stranger.id());
    }

    @ParameterizedTest
    @CsvSource({"ADMIN, false", "SCOREKEEPER, true", "MEMBER, false"})
    void myLeagues_byRole_hasTheLeaguesWhereIAmThat(String role, boolean listed) {
        leagues.changeRole(league, member.id(), "SCOREKEEPER");

        List<String> found = member.tester()
                .document("{ myLeagues(role: %s) { edges { node { id viewerMember { role } } } } }".formatted(role))
                .execute()
                .path("myLeagues.edges[*].node.id")
                .entityList(String.class)
                .get();

        assertThat(found).isEqualTo(listed ? List.of(league) : List.of());
    }

    @Test
    void aListOfMembers_costsTheSame_forOneAndForSixty() {
        String season = leagues.createSeason(league);
        leagues.addPlayerToTeam(leagues.createTeam(season, "Reds"), leagues.memberId(league, member.id()));
        fillUpTo(60);

        for (int size : new int[] {1, 60}) {
            Statements list = StatementCounter.preparedStatements(() -> founder.tester()
                    .document("""
                            { league(idOrSlug: "%s") { members(first: %d) { edges { node {
                              %s joinedAt teams(seasonId: "%s") { id name }
                              canRemove: can(action: REMOVE) canChangeRole: can(action: CHANGE_ROLE)
                            } } } } }
                            """.formatted(league, size, WHO, season))
                    .execute()
                    .path("league.members.edges")
                    .entityList(Object.class)
                    .hasSize(size));
            assertThat(list.count()).as("for %d: %s", size, list).isEqualTo(STATEMENTS_OF_A_MEMBER_LIST);
        }
    }

    @Test
    void typedNamesTheirGamesAndWhoMayRenameThem_costTwoStatementsMore_howeverManyThereAre() {
        String season = leagues.createSeason(league);
        leagues.addPlayerToTeam(leagues.createTeam(season, "Reds"), leagues.addTypedName(league, "Sam"));
        fillUpTo(20);
        for (int number = 0; number < 10; number++) {
            leagues.addTypedName(league, "Name " + number);
        }

        for (int size : new int[] {3, 31}) {
            Statements list = StatementCounter.preparedStatements(() -> founder.tester()
                    .document("""
                            { league(idOrSlug: "%s") { members(first: %d) { edges { node {
                              %s joinedAt gameCount teams(seasonId: "%s") { id name }
                              canRename: can(action: UPDATE) canRemove: can(action: REMOVE)
                              canChangeRole: can(action: CHANGE_ROLE)
                            } } } } }
                            """.formatted(league, size, WHO, season))
                    .execute()
                    .path("league.members.edges")
                    .entityList(Object.class)
                    .hasSize(size));
            assertThat(list.count()).as("for %d: %s", size, list).isEqualTo(STATEMENTS_OF_A_MEMBER_LIST + 2);
        }
    }

    @Test
    void aTypedName_isFoundByName_andHasItsTeam() {
        String season = leagues.createSeason(league);
        String sam = leagues.addTypedName(league, "Sam");
        assertThat(typedNames("filter: { withoutTeamInSeasonId: \"%s\" }".formatted(season)))
                .containsExactly("Sam");

        leagues.addPlayerToTeam(leagues.createTeam(season, "Reds"), sam);

        assertThat(typedNames("filter: { withoutTeamInSeasonId: \"%s\" }".formatted(season)))
                .isEmpty();
        assertThat(typedNames("filter: { nameContains: \"sa\" }")).containsExactly("Sam");
    }

    private List<String> typedNames(String arguments) {
        return members(member.tester(), arguments)
                .path("league.members.edges[?(@.node.person.user == null)].node.person.name")
                .entityList(String.class)
                .get();
    }

    @ParameterizedTest
    @EnumSource(MyList.class)
    void aListOfMyOwn_costsTheSame_forOneAndForSix(MyList list) {
        Account owner = account("mem-owner");
        LeagueTestFixtures own = new LeagueTestFixtures(owner.tester());
        for (int number = 0; number < 6; number++) {
            switch (list) {
                case LEAGUES -> own.createLeague(null, "League " + number, "UNLISTED");
                case GROUPS -> new GroupTestFixtures(owner.tester()).createGroup("Group " + number);
                case ORGANIZATIONS -> own.createOrganization("Organization " + number);
            }
        }

        for (int size : new int[] {1, 6}) {
            Statements page = StatementCounter.preparedStatements(() -> owner.tester()
                    .document("{ %s(first: %d) { edges { node { id name archivedAt viewerMember { %s } } } } }"
                            .formatted(list.query, size, WHO))
                    .execute()
                    .path(list.query + ".edges[*].node.viewerMember.role")
                    .entityList(String.class)
                    .hasSize(size));
            assertThat(page.count()).as("for %d: %s", size, page).isEqualTo(STATEMENTS_OF_A_LIST_OF_MY_OWN);
        }
    }

    private Account joined(String sub) {
        Account account = account(sub);
        leagues.addMember(league, account.tester(), account.id());
        return account;
    }

    private void fillUpTo(int size) {
        Instant joinedAt = Instant.now();
        for (int number = 2; number < size; number++) {
            Long id = nativeId();
            rosters.saveAccount(id, "mem-sub-" + id, "mem" + id, "Many", "Members");
            membershipRows.add(Long.valueOf(league), id, "MEMBER", joinedAt.plusSeconds(number / 4), null);
        }
    }

    private GraphQlTester.Response members(GraphQlTester viewer, String arguments) {
        return viewer.document("""
                        { league(idOrSlug: "%s") { members%s {
                          edges { cursor node { %s } } pageInfo { hasNextPage endCursor }
                        } } }
                        """.formatted(league, arguments.isEmpty() ? "" : "(" + arguments + ")", WHO))
                .execute();
    }

    private static List<Long> userIds(GraphQlTester.Response response) {
        return response.path("league.members.edges[*].node.person.user.id")
                .entityList(Long.class)
                .get();
    }

    private List<Long> found(Account viewer, String name) {
        return userIds(members(viewer.tester(), "filter: { nameContains: \"%s\" }".formatted(name)));
    }

    private List<String> memberIdsFound(Account viewer, String name) {
        return members(viewer.tester(), "filter: { nameContains: \"%s\" }".formatted(name))
                .path("league.members.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private List<Map<String, Object>> edges(Account viewer) {
        return members(viewer.tester(), "")
                .path("league.members.edges")
                .entityList(MAP)
                .get();
    }

    private List<Long> withoutTeam(String season) {
        return userIds(members(founder.tester(), "filter: { withoutTeamInSeasonId: \"%s\" }".formatted(season)));
    }

    private List<String> teamsOf(Account account, String season) {
        return founder.tester()
                .document("""
                        { league(idOrSlug: "%s") { members { edges { node {
                          person { user { id } } teams(seasonId: "%s") { name }
                        } } } } }
                        """.formatted(league, season))
                .execute()
                .path("league.members.edges[?(@.node.person.user.id == '%d')].node.teams[*].name"
                        .formatted(account.id()))
                .entityList(String.class)
                .get();
    }

    private static String nameOf(Account account) {
        return account.tester()
                .document("{ me { displayName } }")
                .execute()
                .path("me.displayName")
                .entity(String.class)
                .get();
    }
}
