package com.wilton.playground.integration;

import static com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.listOf;
import static com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.map;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class ScheduleDraftIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String TWO_TIMES_ON_TWO_COURTS =
            "startTimes: [\"20:15\", \"19:00\"], courts: [\"B\", \"A\"], skipDates: []";
    private static final String ROOM_FOR_TWENTY = """
            startTimes: ["18:00", "19:00", "20:00", "21:00"], courts: ["1", "2", "3", "4", "5"], skipDates: []""";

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
        STRANGER,
        VISITOR
    }

    @BeforeEach
    void aSeason() {
        admin = account("draft-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        organizationId = leagues.createOrganization("Metro");
        leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
    }

    @ParameterizedTest
    @CsvSource({
        "ADMIN, true",
        "ADMIN_OF_THE_ORGANIZATION, true",
        "CAPTAIN, false",
        "MEMBER, false",
        "STRANGER, false",
        "VISITOR, false"
    })
    void onlyAnOrganizerGetsADraft(Person person, boolean allowed) {
        List<String> teams = teams(seasonId, 2);

        Object draft = draftAsReadBy(testerOf(person, teams.getFirst()), "weeks: 1, " + TWO_TIMES_ON_TWO_COURTS);

        if (allowed) {
            assertThat(listOf(draft)).hasSize(1);
        } else {
            assertThat(draft).isNull();
        }
    }

    @Test
    void anArchivedLeague_getsNone() {
        teams(seasonId, 2);
        assertThat(draft("weeks: 1, " + TWO_TIMES_ON_TWO_COURTS)).hasSize(1);

        mutation(admin, "archiveLeague(leagueId: %s)".formatted(leagueId), "");

        assertThat(draftAsReadBy(admin.tester(), "weeks: 1, " + TWO_TIMES_ON_TWO_COURTS))
                .isNull();
    }

    @Test
    void theEvenings_areAWeekApart_inTheOrderOfStartAndCourt_andTwiceTheSameInputGivesTheSame() {
        teams(seasonId, 8);

        List<Map<String, Object>> draft = draft("weeks: 2, " + TWO_TIMES_ON_TWO_COURTS);

        assertThat(draft)
                .extracting(game -> game.get("localStart") + " " + game.get("court"))
                .containsExactly(
                        "2027-01-05T19:00 B",
                        "2027-01-05T19:00 A",
                        "2027-01-05T20:15 B",
                        "2027-01-05T20:15 A",
                        "2027-01-12T19:00 B",
                        "2027-01-12T19:00 A",
                        "2027-01-12T20:15 B",
                        "2027-01-12T20:15 A");
        assertThat(draft("weeks: 2, " + TWO_TIMES_ON_TWO_COURTS)).isEqualTo(draft);
    }

    @Test
    void aSkippedDate_movesTheGamesToTheNextEvening_andTheirNumberStays() {
        teams(seasonId, 4);
        List<Map<String, Object>> without =
                draft("weeks: 3, startTimes: [\"19:00\"], courts: [\"A\", \"B\"], skipDates: []");

        List<Map<String, Object>> with = draft(
                "weeks: 3, startTimes: [\"19:00\"], courts: [\"A\", \"B\"], skipDates: [\"2027-01-12\", \"2027-01-13\"]");

        assertThat(starts(with))
                .containsExactly(
                        "2027-01-05T19:00",
                        "2027-01-05T19:00",
                        "2027-01-19T19:00",
                        "2027-01-19T19:00",
                        "2027-01-26T19:00",
                        "2027-01-26T19:00");
        assertThat(pairs(with)).isEqualTo(pairs(without));
    }

    @Test
    void withoutCourts_oneGameIsPlayedAtATime() {
        teams(seasonId, 4);

        List<Map<String, Object>> draft =
                draft("weeks: 1, startTimes: [\"19:00\", \"20:00\"], courts: [], skipDates: []");

        assertThat(starts(draft)).containsExactly("2027-01-05T19:00", "2027-01-05T20:00");
        assertThat(draft).allSatisfy(game -> assertThat(game.get("court")).isNull());
    }

    @Test
    void aStartTimeOrACourtTypedTwice_isOneOfThem() {
        teams(seasonId, 4);

        assertThat(draft("weeks: 1, startTimes: [\"19:00\", \"19:00\"], courts: [], skipDates: []"))
                .isEmpty();
        assertThat(draft("weeks: 1, startTimes: [\"19:00\"], courts: [\"A\", \"A\"], skipDates: []"))
                .isEmpty();
        assertThat(draft("weeks: 1, startTimes: [\"19:00\"], courts: [\"A\", \"B\"], skipDates: []"))
                .hasSize(2);
    }

    @Test
    void aCourt_isNamedWithoutTheSpacesAroundIt_andABlankOneIsNone() {
        teams(seasonId, 4);
        String oneTime = "weeks: 1, startTimes: [\"19:00\"], skipDates: [], courts: ";

        assertThat(draft(oneTime + "[\"A\", \"A \"]")).isEmpty();
        assertThat(draft(oneTime + "[\"A\", \" \"]")).isEmpty();
        assertThat(draft(oneTime + "[\" A\", \"B \"]"))
                .extracting(game -> game.get("court"))
                .containsExactly("A", "B");
        assertThat(draft("weeks: 1, startTimes: [\"19:00\", \"20:00\"], skipDates: [], courts: [\"\"]"))
                .extracting(game -> game.get("court"))
                .containsExactly(null, null);
    }

    @Test
    void aDivision_getsADraftOfItsOwnTeams_andTheSeasonOneOfAllThatAreNotArchived() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        List<String> inMonday = teamsIn(monday, 2);
        List<String> inTuesday = teamsIn(tuesday, 2);
        List<String> inNone = teams(seasonId, 2);
        archiveAfterAGameAgainst(inMonday.getFirst(), teamsIn(monday, 1).getFirst());

        assertThat(teamsIn(draft(inDivision(monday, 1)))).containsExactlyInAnyOrderElementsOf(inMonday);
        assertThat(teamsIn(draft(inDivision(tuesday, 1)))).containsExactlyInAnyOrderElementsOf(inTuesday);
        assertThat(teamsIn(draft("weeks: 1, " + ROOM_FOR_TWENTY)))
                .containsExactlyInAnyOrderElementsOf(Stream.of(inMonday, inTuesday, inNone)
                        .flatMap(List::stream)
                        .toList());
    }

    @Test
    void aDivisionOfAnotherSeason_isAnsweredLikeAMissingOne() {
        String elsewhere = leagues.createDivision(leagues.createSeason(leagueId, "Autumn"), "Monday");
        String here = leagues.createDivision(seasonId, "Monday");

        assertThat(draftAsReadBy(admin.tester(), inDivision(elsewhere, 1))).isNull();
        assertThat(draftAsReadBy(admin.tester(), inDivision("999999999", 1))).isNull();
        assertThat(draftAsReadBy(admin.tester(), inDivision(here, 1))).isEqualTo(List.of());
    }

    @Test
    void twoToFortyTeamsPlay_inEachDivision() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        teamsIn(monday, 1);
        assertThat(draft(inDivision(monday, 1))).isEmpty();

        teamsIn(monday, 39);
        teamsIn(tuesday, 40);
        assertThat(draft(inDivision(monday, 20))).hasSize(400);
        assertThat(draft(inDivision(tuesday, 20))).hasSize(400);

        teamsIn(monday, 1);
        assertThat(draft(inDivision(monday, 1))).isEmpty();
    }

    @Test
    void inTheNextSeason_otherPairsMeet() {
        String next = leagues.createSeason(leagueId, "Autumn");
        List<String> teams = teams(seasonId, 12);
        List<String> teamsAgain = teams(next, 12);
        String fiveEvenings = "weeks: 5, " + ROOM_FOR_TWENTY;

        List<Set<Integer>> pairs = numbersOfThePairs(draft(fiveEvenings), teams);
        List<Set<Integer>> pairsAgain =
                numbersOfThePairs(listOf(draftAsReadBy(admin.tester(), next, fiveEvenings)), teamsAgain);

        assertThat(pairs).hasSize(30);
        assertThat(pairsAgain).hasSize(30).isNotEqualTo(pairs);
        assertThat(Set.copyOf(pairsAgain)).isNotEqualTo(Set.copyOf(pairs));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "weeks: 21, startTimes: [\"19:00\"], courts: []",
                "weeks: 1, startTimes: [], courts: []",
                "weeks: 1, startTimes: [\"10:00\", \"11:00\", \"12:00\", \"13:00\", \"14:00\", \"15:00\", \"16:00\","
                        + " \"17:00\", \"18:00\"], courts: []",
                "weeks: 1, startTimes: [\"19:00\"], courts: [\"1\", \"2\", \"3\", \"4\", \"5\", \"6\", \"7\", \"8\","
                        + " \"9\", \"10\", \"11\", \"12\", \"13\"]",
                "weeks: 1, startTimes: [\"19:00\"], courts: [\"123456789012345678901234567890123456789012345678901\"]"
            })
    void whatTheFormCannotSend_isABadRequest(String input) {
        teams(seasonId, 2);

        Map<String, Object> answer = admin.tester()
                .document(query(seasonId, input + ", skipDates: []"))
                .execute()
                .returnResponse()
                .toMap();

        assertThat(listOf(answer.get("errors")))
                .extracting(error -> map(error.get("extensions")).get("classification"))
                .containsExactly("BAD_REQUEST");
    }

    @Test
    void theMostThatTheFormCanSend_isAccepted() {
        teams(seasonId, 2);
        String eightTimes = "[\"10:00\", \"11:00\", \"12:00\", \"13:00\", \"14:00\", \"15:00\", \"16:00\", \"17:00\"]";
        String twelveCourts = "[\"%s\", \"2\", \"3\", \"4\", \"5\", \"6\", \"7\", \"8\", \"9\", \"10\", \"11\", \"12\"]"
                .formatted("x".repeat(50));

        assertThat(draft("weeks: 20, startTimes: %s, courts: %s, skipDates: []".formatted(eightTimes, twelveCourts)))
                .hasSize(20);
    }

    @Test
    void aLongDraft_readsItsTeamsAndDivisionsAtOnce() {
        String monday = leagues.createDivision(seasonId, "Monday");
        teamsIn(monday, 2);
        StatementCounter.Statements forOneGame = statementsOfDrafting(inDivision(monday, 1), 1);

        teamsIn(monday, 10);

        StatementCounter.Statements forSixty = statementsOfDrafting(inDivision(monday, 10), 60);
        assertThat(forSixty.count()).as("%s", forSixty).isEqualTo(forOneGame.count());
    }

    private StatementCounter.Statements statementsOfDrafting(String input, int games) {
        return StatementCounter.preparedStatements(
                () -> assertThat(draft(input)).hasSize(games));
    }

    private GraphQlTester testerOf(Person person, String teamId) {
        return switch (person) {
            case ADMIN -> admin.tester();
            case ADMIN_OF_THE_ORGANIZATION -> {
                Account orgAdmin = account("draft-org-admin");
                leagues.addOrgAdmin(organizationId, orgAdmin.tester(), orgAdmin.id());
                yield orgAdmin.tester();
            }
            case CAPTAIN -> {
                Account captain = account("draft-captain");
                leagues.addMember(leagueId, captain.tester(), captain.id());
                leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, captain.id()), captain.id());
                yield captain.tester();
            }
            case MEMBER -> {
                Account member = account("draft-member");
                leagues.addMember(leagueId, member.tester(), member.id());
                yield member.tester();
            }
            case STRANGER -> account("draft-stranger").tester();
            case VISITOR -> graphQlTester;
        };
    }

    private List<String> teams(String season, int number) {
        return IntStream.range(0, number)
                .mapToObj(_ -> leagues.createTeam(season, "Team " + nativeId()))
                .toList();
    }

    private List<String> teamsIn(String divisionId, int number) {
        List<String> teams = teams(seasonId, number);
        teams.forEach(team -> LeagueTestFixtures.putInDivision(jdbcTemplate, team, divisionId));
        return teams;
    }

    private void archiveAfterAGameAgainst(String opponentId, String teamId) {
        leagues.scheduleGame(seasonId, opponentId, teamId, "PUBLIC");
        assertThat(mutation(admin, "deleteLeagueTeam(teamId: %s)".formatted(teamId), ""))
                .containsEntry("__typename", "ArchivedLeagueTeamResponse");
    }

    private static String inDivision(String divisionId, int weeks) {
        return "divisionId: %s, weeks: %d, %s".formatted(divisionId, weeks, ROOM_FOR_TWENTY);
    }

    private List<Map<String, Object>> draft(String input) {
        Object draft = draftAsReadBy(admin.tester(), input);
        assertThat(draft).isNotNull();
        return listOf(draft);
    }

    private Object draftAsReadBy(GraphQlTester viewer, String input) {
        return draftAsReadBy(viewer, seasonId, input);
    }

    private Object draftAsReadBy(GraphQlTester viewer, String season, String input) {
        Map<String, Object> response =
                viewer.document(query(season, input)).execute().returnResponse().toMap();
        assertThat(response.get("errors")).isNull();
        Map<String, Object> league = map(map(response.get("data")).get("league"));
        return map(league.get("season")).get("scheduleDraft");
    }

    private String query(String season, String input) {
        return """
                query { league(idOrSlug: %s) { season(id: %s) {
                  scheduleDraft(input: { firstDate: "2027-01-05", %s }) {
                    homeTeam { id name division { name } } awayTeam { id name division { name } } localStart court
                  }
                } } }
                """.formatted(leagueId, season, input);
    }

    private static List<Object> starts(List<Map<String, Object>> draft) {
        return draft.stream().map(game -> game.get("localStart")).toList();
    }

    private static List<List<String>> pairs(List<Map<String, Object>> draft) {
        return draft.stream()
                .map(game -> List.of(teamId(game, "homeTeam"), teamId(game, "awayTeam")))
                .toList();
    }

    private static List<String> teamsIn(List<Map<String, Object>> draft) {
        return pairs(draft).stream().flatMap(List::stream).toList();
    }

    private static List<Set<Integer>> numbersOfThePairs(List<Map<String, Object>> draft, List<String> teams) {
        List<Set<Integer>> numbers = new ArrayList<>();
        for (List<String> pair : pairs(draft)) {
            numbers.add(Set.of(teams.indexOf(pair.getFirst()), teams.indexOf(pair.getLast())));
        }
        return numbers;
    }

    private static String teamId(Map<String, Object> game, String side) {
        return (String) map(game.get(side)).get("id");
    }
}
