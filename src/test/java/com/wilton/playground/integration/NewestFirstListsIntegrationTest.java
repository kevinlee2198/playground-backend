package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class NewestFirstListsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final Instant MADE = Instant.parse("2026-01-01T00:00:00Z");

    private Account founder;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void founder() {
        founder = account("newest-first-founder");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
    }

    @Test
    void theSeasonsOfALeague() {
        String league = createLeague();
        for (int season = 2; season <= 4; season++) {
            leagues.createSeason(league);
        }
        List<String> seasons = jdbcTemplate.queryForList(
                "select id from season where league_id = ?", String.class, Long.valueOf(league));

        assertNewestFirst("season", seasons, founder, "league(idOrSlug: \"%s\")".formatted(league), "seasons");
    }

    @Test
    void myLeagues() {
        assertNewestFirst("community", four(this::createLeague), founder, null, "myLeagues");
    }

    @Test
    void myOrganizations() {
        List<String> organizations = four(() -> leagues.createOrganization("Hoops"));

        assertNewestFirst("community", organizations, founder, null, "myOrganizations");
    }

    @Test
    void myGroups() {
        assertNewestFirst("community", four(() -> groups.createGroup("Hoops")), founder, null, "myGroups");
    }

    @Test
    void theWeeklyGamesOfAGroup() {
        String group = groups.createGroup("Hoops");
        List<String> series = four(() -> groups.createGameSeries(group));

        assertNewestFirst("game_series", series, founder, "group(id: \"%s\")".formatted(group), "gameSeries");
    }

    @Test
    void theOpenInvitationsOfALeague_aGroupAndAnOrganization() {
        String league = createLeague();
        assertOpenInvitationsNewestFirst("leagueId", league, "league(idOrSlug: \"%s\")");
        String group = groups.createGroup("Hoops");
        assertOpenInvitationsNewestFirst("groupId", group, "group(id: \"%s\")");
        String organization = leagues.createOrganization("Hoops");
        assertOpenInvitationsNewestFirst("organizationId", organization, "organization(id: \"%s\")");
    }

    @Test
    void myInvitations() {
        Account invitee = account("newest-first-invitee");
        List<String> invitations = Stream.of(
                        invited("leagueId", createLeague(), invitee.id()),
                        invited("groupId", groups.createGroup("Hoops"), invitee.id()),
                        invited("organizationId", leagues.createOrganization("Hoops"), invitee.id()),
                        invited("leagueId", createLeague(), invitee.id()))
                .toList();

        List<String> newestFirst = newestFirstWhereTheNewestHasTheLowestId("invitation", invitations);

        assertThat(forwards(invitee, null, "myInvitations")).isEqualTo(newestFirst);
    }

    @Test
    void aCursorOfAListOrderedByIdAlone_isRefused() {
        createLeague();
        String cursor = founder.tester()
                .document("{ leagues(first: 1) { pageInfo { endCursor } } }")
                .execute()
                .path("leagues.pageInfo.endCursor")
                .entity(String.class)
                .get();

        founder.tester()
                .document("{ myLeagues(first: 1, after: \"%s\") { edges { node { id } } } }".formatted(cursor))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .containsExactly("BAD_REQUEST"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"first", "last"})
    void aPageOfNoEntries_isRefused_andOneOfASingleEntryIsNot(String argument) {
        String group = groups.createGroup("Hoops");
        List<String> series = List.of(groups.createGameSeries(group), groups.createGameSeries(group));
        String parent = "group(id: \"%s\")".formatted(group);

        founder.tester()
                .document("{ %s { gameSeries(%s: 0) { edges { node { id } } } } }".formatted(parent, argument))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .containsExactly("BAD_REQUEST"));
        assertThat(page(founder, parent, "gameSeries", argument + ": 1").ids())
                .singleElement()
                .isIn(series);
    }

    private void assertOpenInvitationsNewestFirst(String ref, String community, String query) {
        List<String> invitations = four(() -> invited(ref, community, savedAccount()));

        List<String> newestFirst = newestFirstWhereTheNewestHasTheLowestId("invitation", invitations);

        assertThat(forwards(founder, query.formatted(community), "openInvitations"))
                .isEqualTo(newestFirst);
    }

    private void assertNewestFirst(String table, List<String> made, Account viewer, String parent, String list) {
        List<String> newestFirst = newestFirstWhereTheNewestHasTheLowestId(table, made);

        assertThat(forwards(viewer, parent, list)).isEqualTo(newestFirst);
        assertThat(backwards(viewer, parent, list)).isEqualTo(newestFirst);
    }

    private List<String> newestFirstWhereTheNewestHasTheLowestId(String table, List<String> made) {
        List<Long> ids = made.stream().map(Long::valueOf).sorted().toList();
        Long newest = ids.get(0);
        Long oneOfTwoAtOnce = ids.get(1);
        Long otherOfTwoAtOnce = ids.get(2);
        Long oldest = ids.get(3);
        setMade(table, newest, MADE.plusSeconds(120));
        setMade(table, oneOfTwoAtOnce, MADE.plusSeconds(60));
        setMade(table, otherOfTwoAtOnce, MADE.plusSeconds(60));
        setMade(table, oldest, MADE);
        return Stream.of(newest, otherOfTwoAtOnce, oneOfTwoAtOnce, oldest)
                .map(String::valueOf)
                .toList();
    }

    private void setMade(String table, Long id, Instant when) {
        assertThat(jdbcTemplate.update(
                        "update %s set created_date = ? where id = ?".formatted(table), Timestamp.from(when), id))
                .isOne();
    }

    private static List<String> four(Supplier<String> make) {
        return Stream.generate(make).limit(4).toList();
    }

    private String createLeague() {
        return leagues.createLeague(null, "Hoops", "PUBLIC");
    }

    private String invited(String ref, String community, Long person) {
        return MemberTestFixtures.invite(founder.tester(), ref, community, person);
    }

    private Long savedAccount() {
        Long id = nativeId();
        rosters.saveAccount(id, "newest-first-sub-" + id, "newest" + id, "Saved", "Account");
        return id;
    }

    private static List<String> forwards(Account viewer, String parent, String list) {
        List<String> all = new ArrayList<>();
        String arguments = "first: 2";
        boolean more = true;
        while (more) {
            Page page = page(viewer, parent, list, arguments);
            all.addAll(page.ids());
            arguments = "first: 2, after: \"%s\"".formatted(page.info().get("endCursor"));
            more = (boolean) page.info().get("hasNextPage");
        }
        return all;
    }

    private static List<String> backwards(Account viewer, String parent, String list) {
        List<String> all = new ArrayList<>();
        String arguments = "last: 2";
        boolean more = true;
        while (more) {
            Page page = page(viewer, parent, list, arguments);
            all.addAll(0, page.ids());
            arguments = "last: 2, before: \"%s\"".formatted(page.info().get("startCursor"));
            more = (boolean) page.info().get("hasPreviousPage");
        }
        return all;
    }

    private static Page page(Account viewer, String parent, String list, String arguments) {
        String field = "%s(%s) { edges { node { id } } pageInfo { hasNextPage hasPreviousPage startCursor endCursor } }"
                .formatted(list, arguments);
        GraphQlTester.Response response = viewer.tester()
                .document(parent == null ? "{ " + field + " }" : "{ parent: " + parent + " { " + field + " } }")
                .execute();
        String path = parent == null ? list : "parent." + list;
        return new Page(
                response.path(path + ".edges[*].node.id")
                        .entityList(String.class)
                        .hasSizeLessThan(3)
                        .get(),
                response.path(path + ".pageInfo").entity(MAP).get());
    }

    private record Page(List<String> ids, Map<String, Object> info) {}
}
