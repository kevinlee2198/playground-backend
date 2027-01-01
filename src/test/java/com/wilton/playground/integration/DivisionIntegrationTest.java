package com.wilton.playground.integration;

import static com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.service.SeasonService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.GraphQlTester;

class DivisionIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CREATED = "CreateDivisionResponse";
    private static final String RENAMED = "RenameDivisionResponse";
    private static final String DELETED = "DeleteDivisionResponse";
    private static final String INPUT = "InputError";

    @Autowired
    private SeasonService seasonService;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String organizationId;
    private String leagueId;
    private String seasonId;

    enum Person {
        ADMIN,
        ADMIN_OF_THE_ORGANIZATION,
        CAPTAIN,
        MEMBER,
        STRANGER
    }

    @BeforeEach
    void aSeason() {
        admin = account("division-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        organizationId = leagues.createOrganization("Metro");
        leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
    }

    @Test
    void aTeam_standsOnlyInADivisionOfItsOwnSeason() {
        String team = leagues.createTeam(seasonId, "Reds");
        String own = leagues.createDivision(seasonId, "Monday");
        String ofAnotherSeason = leagues.createDivision(leagues.createSeason(leagueId, "Autumn"), "Monday");

        assertThatThrownBy(() -> LeagueTestFixtures.putInDivision(jdbcTemplate, team, ofAnotherSeason))
                .isInstanceOf(DataIntegrityViolationException.class);

        LeagueTestFixtures.putInDivision(jdbcTemplate, team, own);
        assertThat(divisionOf(team)).isEqualTo(own);
    }

    @Test
    void aSeasonWithTeamsInDivisionsAndPlannedGames_isDeletedWithAllOfThem() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        String reds = leagues.createTeam(seasonId, "Reds");
        String blues = leagues.createTeam(seasonId, "Blues");
        LeagueTestFixtures.putInDivision(jdbcTemplate, reds, monday);
        LeagueTestFixtures.putInDivision(jdbcTemplate, blues, tuesday);
        leagues.createTeam(seasonId, "Greens");
        leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");

        assertThat(answer(admin, "deleteSeason(seasonId: %s)".formatted(seasonId)))
                .isEqualTo("DeleteSeasonResponse");

        assertThat(jdbcTemplate.queryForObject(
                        "select (select count(*) from division) + (select count(*) from league_team)"
                                + " + (select count(*) from game)",
                        Long.class))
                .isZero();
    }

    @Test
    void createdAgain_isTheSameOne_alsoOnceTheLeagueIsArchived() {
        String call = create(seasonId, UUID.randomUUID(), "Monday");
        String first = created(call);

        assertThat(created(call)).isEqualTo(first);
        archiveTheLeague();
        assertThat(created(call)).isEqualTo(first);

        assertThat(names()).containsExactly("Monday");
    }

    @Test
    void aName_isInASeasonOnce_whateverItsCase() {
        String first = leagues.createDivision(seasonId, "Co-ed");
        String second = leagues.createDivision(seasonId, "Monday");

        assertThat(answer(admin, create("co-ed"))).isEqualTo(INPUT);
        assertThat(answer(admin, create(" Co-ed "))).isEqualTo(INPUT);
        assertThat(answer(admin, rename(second, "CO-ED"))).isEqualTo(INPUT);
        assertThat(names()).containsExactly("Co-ed", "Monday");

        assertThat(answer(admin, create(leagues.createSeason(leagueId, "Autumn"), UUID.randomUUID(), "co-ed")))
                .isEqualTo(CREATED);
        assertThat(answer(admin, rename(first, "CO-ED"))).isEqualTo(RENAMED);
        assertThat(names()).containsExactly("CO-ED", "Monday");
    }

    @Test
    void aName_hasBetweenOneAndSixtyCharacters() {
        String longest = "x".repeat(60);
        String division = leagues.createDivision(seasonId, "Monday");

        for (String refused : List.of("", "  ", longest + "x")) {
            assertThat(answer(admin, create(refused))).isEqualTo(INPUT);
            assertThat(answer(admin, rename(division, refused))).isEqualTo(INPUT);
        }
        assertThat(answer(admin, create(longest))).isEqualTo(CREATED);

        assertThat(names()).containsExactly("Monday", longest);
    }

    @Test
    void twoOrganizersMakeTheSameNameAtOnce_oneGetsIt_andTheOtherIsAskedForAnotherName() throws Exception {
        Account other = anotherAdmin();

        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate =
                        GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            gate.hold();
            Future<String> mine = pool.submit(() -> answer(admin, create("Co-ed")));
            Future<String> theirs = pool.submit(() -> answer(other, create("co-ed")));
            gate.awaitWaiters(2);
            gate.release();

            assertThat(List.of(
                            mine.get(WAITER_SECONDS, TimeUnit.SECONDS), theirs.get(WAITER_SECONDS, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(CREATED, INPUT);
        }
        assertThat(names()).hasSize(1);
    }

    @Test
    void aSeasonDeletedMeanwhile_getsNoDivision() throws Exception {
        String answer = waiterBehind(
                "deleteSeason " + seasonId,
                () -> seasonService.deleteSeason(Long.valueOf(seasonId), admin.principal()),
                () -> answer(admin, create("Monday")));

        assertThat(answer).isEqualTo(REFUSED);
    }

    @Test
    void aSeasonThatEndedMeanwhile_getsNoDivision() throws Exception {
        String answer = waiterBehind(
                "setSeasonStatus " + seasonId,
                () -> seasonService.setSeasonStatus(Long.valueOf(seasonId), SeasonStatus.COMPLETED, admin.principal()),
                () -> answer(admin, create("Monday")));

        assertThat(answer).isEqualTo(REFUSED);
    }

    @Test
    void aSeason_holdsTwentyDivisions() {
        String one = leagues.createDivision(seasonId, "Division 1");
        for (int number = 2; number <= 20; number++) {
            leagues.createDivision(seasonId, "Division " + number);
        }

        assertThat(answer(admin, create("Division 21"))).isEqualTo(INPUT);
        assertThat(names()).hasSize(20);

        assertThat(answer(admin, delete(one))).isEqualTo(DELETED);
        assertThat(answer(admin, create("Division 21"))).isEqualTo(CREATED);
    }

    @Test
    void aDivisionWithATeam_isKept_andOneWithOnlyAnArchivedTeamIsDeletedWithoutTheTeam() {
        String division = leagues.createDivision(seasonId, "Monday");
        String team = leagues.createTeam(seasonId, "Reds");
        leagues.scheduleGame(seasonId, team, leagues.createTeam(seasonId, "Blues"), "PUBLIC");
        LeagueTestFixtures.putInDivision(jdbcTemplate, team, division);

        assertThat(canDelete(admin.tester(), division)).isFalse();
        assertThat(answer(admin, delete(division))).isEqualTo(REFUSED);
        assertThat(divisionOf(team)).isEqualTo(division);

        assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(team)))
                .isEqualTo("ArchivedLeagueTeamResponse");

        assertThat(canDelete(admin.tester(), division)).isTrue();
        assertThat(answer(admin, delete(division))).isEqualTo(DELETED);
        assertThat(names()).isEmpty();
        assertThat(divisionOf(team)).isNull();
        assertThat(answer(admin, delete(division))).isEqualTo(REFUSED);
    }

    @Test
    void divisions_comeInTheOrderOfMaking_notOfTheirIds() {
        insertDivision("Second", Instant.parse("2026-02-01T00:00:00Z"));
        insertDivision("First", Instant.parse("2026-01-01T00:00:00Z"));

        assertThat(names()).containsExactly("First", "Second");
    }

    @ParameterizedTest
    @CsvSource({"ADMIN, true", "ADMIN_OF_THE_ORGANIZATION, true", "CAPTAIN, false", "MEMBER, false", "STRANGER, false"})
    void onlyAnOrganizerChangesDivisions_andThePageIsToldTheSame(Person person, boolean allowed) {
        String division = leagues.createDivision(seasonId, "Monday");
        Account viewer = viewerWhoIs(person);

        assertThat(canDelete(viewer.tester(), division)).isEqualTo(allowed);
        assertThat(answer(viewer, create("Tuesday"))).isEqualTo(allowed ? CREATED : REFUSED);
        assertThat(answer(viewer, rename(division, "Wednesday"))).isEqualTo(allowed ? RENAMED : REFUSED);
        assertThat(names()).containsExactlyElementsOf(allowed ? List.of("Wednesday", "Tuesday") : List.of("Monday"));
        assertThat(answer(viewer, delete(division))).isEqualTo(allowed ? DELETED : REFUSED);
        assertThat(names()).containsExactlyElementsOf(allowed ? List.of("Tuesday") : List.of("Monday"));
    }

    @Test
    void theDivisionsOfAnArchivedLeague_stayAsTheyAre() {
        String division = leagues.createDivision(seasonId, "Monday");
        archiveTheLeague();

        assertThat(canDelete(admin.tester(), division)).isFalse();
        assertThat(answer(admin, create("Tuesday"))).isEqualTo(REFUSED);
        assertThat(answer(admin, rename(division, "Tuesday"))).isEqualTo(REFUSED);
        assertThat(answer(admin, delete(division))).isEqualTo(REFUSED);
        assertThat(names()).containsExactly("Monday");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "UNLISTED"})
    void whoReadsTheSeason_readsItsDivisions(String visibility) {
        String division = leagues.createDivision(seasonId, "Monday");
        String team = leagues.createTeam(seasonId, "Reds");
        LeagueTestFixtures.putInDivision(jdbcTemplate, team, division);
        leagues.createTeam(seasonId, "Blues");
        assertThat(answer(
                        admin, "updateLeague(input: { leagueId: %s, visibility: %s })".formatted(leagueId, visibility)))
                .isEqualTo("UpdateLeagueResponse");
        Account member = viewerWhoIs(Person.MEMBER);
        Account stranger = account("division-stranger");

        Map<String, Object> season = Map.of(
                "divisions",
                List.of(Map.of("id", division, "name", "Monday", "can", false)),
                "teams",
                Map.of(
                        "edges",
                        List.of(
                                Map.of("node", Map.of("name", "Reds", "division", Map.of("id", division))),
                                Map.of("node", withoutDivision("Blues")))));
        Map<String, Object> outside = "PUBLIC".equals(visibility) ? season : null;
        assertThat(seasonAsReadBy(member.tester())).isEqualTo(season);
        assertThat(seasonAsReadBy(stranger.tester())).isEqualTo(outside);
        assertThat(seasonAsReadBy(graphQlTester)).isEqualTo(outside);
    }

    @Test
    void aSeasonWithoutDivisions_hasAnEmptyList() {
        assertThat(names()).isEmpty();
    }

    @Test
    void severalDivisions_areReadAtOnce() {
        String team = leagues.createTeam(seasonId, "Reds");
        LeagueTestFixtures.putInDivision(jdbcTemplate, team, leagues.createDivision(seasonId, "Division 1"));
        StatementCounter.Statements forOne = statementsOfReadingTheSeason();

        for (int number = 2; number <= 6; number++) {
            LeagueTestFixtures.putInDivision(
                    jdbcTemplate,
                    leagues.createTeam(seasonId, "Team " + number),
                    leagues.createDivision(seasonId, "Division " + number));
        }

        StatementCounter.Statements forSix = statementsOfReadingTheSeason();
        assertThat(forSix.count()).as("%s", forSix).isEqualTo(forOne.count());
    }

    @Test
    void whetherADivisionCanGo_isAnsweredWithoutReadingTheSchedule() {
        leagues.createDivision(seasonId, "Division 1");

        assertThat(statementsOfReadingTheSeason().statements())
                .noneMatch(statement -> statement.sql().contains("from game g"));
    }

    private StatementCounter.Statements statementsOfReadingTheSeason() {
        return StatementCounter.preparedStatements(
                () -> assertThat(seasonAsReadBy(admin.tester())).isNotNull());
    }

    private Account viewerWhoIs(Person person) {
        return switch (person) {
            case ADMIN -> admin;
            case ADMIN_OF_THE_ORGANIZATION -> {
                Account orgAdmin = account("division-org-admin");
                leagues.addOrgAdmin(organizationId, orgAdmin.tester(), orgAdmin.id());
                yield orgAdmin;
            }
            case CAPTAIN -> {
                Account captain = account("division-captain");
                leagues.addMember(leagueId, captain.tester(), captain.id());
                leagues.rosterAndCaptain(
                        leagues.createTeam(seasonId, "Reds"), leagues.memberId(leagueId, captain.id()), captain.id());
                yield captain;
            }
            case MEMBER -> {
                Account member = account("division-member");
                leagues.addMember(leagueId, member.tester(), member.id());
                yield member;
            }
            case STRANGER -> account("division-stranger");
        };
    }

    private Account anotherAdmin() {
        Account other = account("division-other-admin");
        leagues.addMember(leagueId, other.tester(), other.id());
        leagues.changeRole(leagueId, other.id(), "ADMIN");
        return other;
    }

    private void archiveTheLeague() {
        assertThat(answer(admin, "archiveLeague(leagueId: %s)".formatted(leagueId)))
                .isEqualTo("ArchiveLeagueResponse");
    }

    private void insertDivision(String name, Instant createdDate) {
        jdbcTemplate.update(
                "insert into division (id, season_id, name, created_date) values (?, ?, ?, ?)",
                nativeId(),
                Long.valueOf(seasonId),
                name,
                Timestamp.from(createdDate));
    }

    private String create(String name) {
        return create(seasonId, UUID.randomUUID(), name);
    }

    private static String create(String seasonId, UUID requestId, String name) {
        return "createDivision(input: { requestId: \"%s\", seasonId: %s, name: \"%s\" })"
                .formatted(requestId, seasonId, name);
    }

    private static String rename(String divisionId, String name) {
        return "renameDivision(input: { divisionId: %s, name: \"%s\" })".formatted(divisionId, name);
    }

    private static String delete(String divisionId) {
        return "deleteDivision(divisionId: %s)".formatted(divisionId);
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private String created(String call) {
        Map<String, Object> answer = mutation(admin, call, "... on CreateDivisionResponse { division { id } }");
        assertThat(answer).containsEntry("__typename", CREATED);
        return (String) ((Map<?, ?>) answer.get("division")).get("id");
    }

    private String divisionOf(String teamId) {
        return jdbcTemplate.queryForObject(
                "select division_id::text from league_team where id = ?", String.class, Long.valueOf(teamId));
    }

    private List<String> names() {
        return admin.tester()
                .document("query { league(idOrSlug: %s) { season(id: %s) { divisions { name } } } }"
                        .formatted(leagueId, seasonId))
                .execute()
                .path("league.season.divisions[*].name")
                .entityList(String.class)
                .get();
    }

    private boolean canDelete(GraphQlTester viewer, String divisionId) {
        return viewer.document(
                        "query { league(idOrSlug: %s) { season(id: %s) { divisions { id can(action: DELETE) } } } }"
                                .formatted(leagueId, seasonId))
                .execute()
                .path("league.season.divisions[?(@.id == '%s')].can".formatted(divisionId))
                .entityList(Boolean.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private static Map<String, Object> withoutDivision(String name) {
        Map<String, Object> team = new HashMap<>();
        team.put("name", name);
        team.put("division", null);
        return team;
    }

    private Object seasonAsReadBy(GraphQlTester viewer) {
        Map<String, Object> data = map(viewer.document("""
                        query { league(idOrSlug: %s) { season(id: %s) {
                          divisions { id name can(action: DELETE) }
                          teams(first: 20) { edges { node { name division { id } } } }
                        } } }
                        """.formatted(leagueId, seasonId))
                .execute()
                .returnResponse()
                .toMap()
                .get("data"));
        Map<String, Object> league = data == null ? null : map(data.get("league"));
        return league == null ? null : league.get("season");
    }
}
