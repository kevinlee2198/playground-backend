package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.util.StringUtils;

class CreatedOnceIntegrationTest extends AbstractFollowIntegrationTest {

    enum Kind {
        LEAGUE("community", """
                createLeague(input: {
                  requestId: "%s", organizationId: %s, name: "Hoops", timezone: "America/New_York",
                  firstSeasonName: "Season 1",
                  gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                })""", "league { id }", "archiveLeague(leagueId: %s)"),
        GROUP(
                "community",
                "createGroup(input: { requestId: \"%s\", name: \"Pickup\", timezone: \"America/New_York\" })",
                "group { id }",
                "archiveGroup(groupId: %s)"),
        ORGANIZATION(
                "community",
                "createOrganization(input: { requestId: \"%s\", name: \"Metro\" })",
                "organization { id }",
                "archiveOrganization(organizationId: %s)"),
        SEASON(
                "season",
                "createSeason(input: { requestId: \"%s\", leagueId: %s, name: \"Spring\" })",
                "season { id }",
                "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })");

        private final String table;
        private final String create;
        private final String selection;
        private final String close;

        Kind(String table, String create, String selection, String close) {
            this.table = table;
            this.create = create;
            this.selection = selection;
            this.close = close;
        }
    }

    private final UUID requestId = UUID.randomUUID();

    private Account founder;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void aFounder() {
        founder = account("once-founder");
        leagues = new LeagueTestFixtures(founder.tester());
    }

    @ParameterizedTest
    @EnumSource
    void createdAgain_isTheSameOne_alsoAfterItWasClosed(Kind kind) {
        String call = call(kind, parentOf(kind));
        long before = rows(kind);
        String first = created(founder, kind, call);

        assertThat(created(founder, kind, call)).isEqualTo(first);
        assertThat((String) mutation(founder, kind.close.formatted(first), "").get("__typename"))
                .endsWith("Response");
        assertThat(created(founder, kind, call)).isEqualTo(first);

        assertThat(rows(kind)).isEqualTo(before + 1);
    }

    @Test
    void aNewLeague_hasOneSeason_alsoWhenItIsCreatedAgain() {
        String call = call(Kind.LEAGUE, parentOf(Kind.LEAGUE));
        String league = created(founder, Kind.LEAGUE, call);
        created(founder, Kind.LEAGUE, call);

        assertThat(jdbcTemplate.queryForList(
                        "select name, status, start_date, end_date from season where league_id = ?",
                        Long.valueOf(league)))
                .singleElement()
                .satisfies(season -> assertThat(season)
                        .containsEntry("name", "Season 1")
                        .containsEntry("status", "ACTIVE")
                        .containsEntry("start_date", null)
                        .containsEntry("end_date", null));
    }

    @ParameterizedTest
    @EnumSource
    void createdTwiceAtOnce_isOne_andBothAreAnsweredWithIt(Kind kind) throws Exception {
        String call = call(kind, parentOf(kind));
        long before = rows(kind);

        List<String> answers = twiceAtOnce(kind.table, () -> created(founder, kind, call));

        assertThat(answers.getFirst()).isEqualTo(answers.getLast());
        assertThat(rows(kind)).isEqualTo(before + 1);
    }

    @ParameterizedTest
    @EnumSource
    void theSameIdOfTwoPeople_makesTwo(Kind kind) {
        Account other = account("once-other");
        String parent = parentOf(kind);
        if (kind == Kind.LEAGUE) {
            leagues.addOrgAdmin(parent, other.tester(), other.id());
        }
        if (kind == Kind.SEASON) {
            leagues.addMember(parent, other.tester(), other.id());
            leagues.changeRole(parent, other.id(), "ADMIN");
        }

        String mine = created(founder, kind, call(kind, parent));
        String theirs = created(other, kind, call(kind, parent));

        assertThat(theirs).isNotEqualTo(mine);
    }

    @ParameterizedTest
    @EnumSource(names = {"LEAGUE", "SEASON"})
    void theSameIdInAnotherPlace_isRefused_andCreatesNothing(Kind kind) {
        String place = parentOf(kind);
        String otherPlace = parentOf(kind);
        created(founder, kind, call(kind, place));
        long before = rows(kind);

        assertThat(mutation(founder, call(kind, otherPlace), "").get("__typename"))
                .isEqualTo(REFUSED);

        assertThat(rows(kind)).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource(names = "SEASON", mode = EnumSource.Mode.EXCLUDE)
    void theSameIdForAnotherKind_isRefused_andCreatesNothing(Kind kind) {
        String call = call(kind, parentOf(kind));
        Kind other = kind == Kind.GROUP ? Kind.ORGANIZATION : Kind.GROUP;
        created(founder, other, call(other, null));
        long before = rows(kind);

        assertThat(mutation(founder, call, "").get("__typename")).isEqualTo(REFUSED);

        assertThat(rows(kind)).isEqualTo(before);
    }

    @Test
    void aGroupCreatedAgain_bySomebodyWhoHasLeftIt_isRefused() {
        GroupTestFixtures groups = new GroupTestFixtures(founder.tester());
        String call = call(Kind.GROUP, null);
        String group = created(founder, Kind.GROUP, call);
        Account other = account("once-other");
        groups.addMember(group, other.tester(), other.id());
        groups.changeRole(group, other.id(), "ADMIN");
        MemberTestFixtures.does(founder.tester(), MemberTestFixtures.leave("groupId", group));

        assertThat(mutation(founder, call, "").get("__typename")).isEqualTo(REFUSED);
    }

    private String parentOf(Kind kind) {
        return switch (kind) {
            case LEAGUE -> leagues.createOrganization("Harbor");
            case SEASON -> leagues.createLeague(leagues.createOrganization("Harbor"), "Runners", "UNLISTED");
            case GROUP, ORGANIZATION -> null;
        };
    }

    private String call(Kind kind, String parent) {
        return kind.create.formatted(requestId, parent);
    }

    private static String created(Account caller, Kind kind, String call) {
        String response = StringUtils.capitalize(call.substring(0, call.indexOf('('))) + "Response";
        Map<String, Object> answer = mutation(caller, call, "... on " + response + " { " + kind.selection + " }");
        assertThat(answer.get("__typename")).isEqualTo(response);
        String field = kind.selection.substring(0, kind.selection.indexOf(' '));
        return (String) ((Map<?, ?>) answer.get(field)).get("id");
    }

    private long rows(Kind kind) {
        return jdbcTemplate.queryForObject("select count(*) from " + kind.table, Long.class);
    }

    private List<String> twiceAtOnce(String table, Callable<String> call) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "Inserts into " + table,
                        () -> jdbcTemplate.execute("lock table " + table + " in share row exclusive mode"))) {
            gate.hold();
            Future<String> first = pool.submit(call);
            Future<String> second = pool.submit(call);
            gate.awaitWaitersOn("insert into " + table, 2);
            gate.release();
            return List.of(first.get(WAITER_SECONDS, TimeUnit.SECONDS), second.get(WAITER_SECONDS, TimeUnit.SECONDS));
        }
    }
}
