package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HistoryOfAResultIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account admin;
    private Account redsCaptain;
    private Account bluesCaptain;
    private String leagueId;
    private String gameId;
    private String reds;
    private String blues;

    @BeforeEach
    void aGameOfTheRedsAndTheBlues() {
        admin = account("history-admin");
        redsCaptain = account("history-reds");
        bluesCaptain = account("history-blues");
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("History Org"), "History League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String redsId = leagues.createTeam(seasonId, "Reds");
        String bluesId = leagues.createTeam(seasonId, "Blues");
        captains(leagues, leagueId, redsCaptain, redsId);
        captains(leagues, leagueId, bluesCaptain, bluesId);
        gameId = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        reds = leagues.sideId(gameId, "Reds");
        blues = leagues.sideId(gameId, "Blues");
    }

    @Test
    void everyChangeIsListed_newestFirst_withWhoDidIt_evenAnAdminWhoIsNotInTheGame() {
        change(redsCaptain, report(3, 1));
        object();
        change(admin, report(2, 2));
        change(admin, LeagueTestFixtures.reopen(gameId));
        change(admin, LeagueTestFixtures.forfeit(gameId, blues));

        assertThat(history(redsCaptain))
                .containsExactly(
                        "GAME_FORFEITED by history-admin null->null won by Blues note null",
                        "RESULT_REOPENED by history-admin [2, 2]->null won by null note Wrong score",
                        "SCORE_SET by history-admin null->[2, 2] won by null note null",
                        "RESULT_OBJECTED by history-blues [3, 1]->null won by null note It was 1:3",
                        "RESULT_SENT by history-reds null->[3, 1] won by null note null");
    }

    @Test
    void somebodyInABlock_hasNoNameAndNoNote_onBothSides() {
        change(redsCaptain, report(3, 1));
        object();
        block(redsCaptain, bluesCaptain);

        assertThat(history(redsCaptain))
                .containsExactly(
                        "RESULT_OBJECTED by null [3, 1]->null won by null note null",
                        "RESULT_SENT by history-reds null->[3, 1] won by null note null");
        assertThat(history(bluesCaptain))
                .containsExactly(
                        "RESULT_OBJECTED by history-blues [3, 1]->null won by null note It was 1:3",
                        "RESULT_SENT by null null->[3, 1] won by null note null");
    }

    @Test
    void theReasonOfAReopening_isReadAcrossABlock_withoutTheAdminsName_andOnlyByWhoReadsNotes() {
        Account member = account("history-member");
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        leagues.addMember(leagueId, member.tester(), member.id());
        change(admin, LeagueTestFixtures.forfeit(gameId, blues));
        change(admin, LeagueTestFixtures.reopen(gameId));
        block(redsCaptain, admin);
        block(admin, bluesCaptain);

        assertThat(List.of(redsCaptain, bluesCaptain))
                .allSatisfy(captain -> assertThat(history(captain))
                        .first()
                        .isEqualTo("RESULT_REOPENED by null null->null won by null note Wrong score"));
        assertThat(history(member))
                .first()
                .isEqualTo("RESULT_REOPENED by history-admin null->null won by null note null");
    }

    @Test
    void whatTheAppDidItself_isByNobody() {
        recordByHand("RESULT_CONFIRMED", null);

        assertThat(map(changes(redsCaptain, "first: 1").getFirst().get("node"))).containsEntry("by", null);
    }

    @Test
    void changesOfTheSameMoment_arePagedInOneOrder_withNoneTwiceOrMissing() {
        List<String> newestFirst = new ArrayList<>();
        for (int number = 0; number < 5; number++) {
            newestFirst.addFirst(recordByHand("RESULT_SENT", redsCaptain.id()));
        }

        List<String> read = new ArrayList<>();
        List<Map<String, Object>> page = changes(redsCaptain, "first: 2");
        while (!page.isEmpty()) {
            page.forEach(edge -> read.add((String) map(edge.get("node")).get("id")));
            page = changes(
                    redsCaptain,
                    "first: 2, after: \"%s\"".formatted(page.getLast().get("cursor")));
        }

        assertThat(read).containsExactlyElementsOf(newestFirst);
    }

    @Test
    void aGameOfNoLeague_showsItsHistoryToItsPeopleOnly() {
        Sides sides = plannedTeams(admin, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        gameId = sides.gameId();
        change(
                admin,
                "recordGameWithoutScore(input: { gameId: %s, winnerSideId: %s })".formatted(gameId, sides.first()));

        assertThat(history(admin)).containsExactly("WINNER_STATED by history-admin null->null won by Home note null");
        assertThat(game(redsCaptain, "first: 1").get("changes")).isNull();
    }

    @Test
    void aGroupsGame_showsItsHistoryToAMemberWhoIsNotInIt_andToNobodyOutsideTheGroup() {
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupId = groups.createGroup("History Group");
        groups.addMember(groupId, redsCaptain.tester(), redsCaptain.id());
        gameId = createdGame(
                admin,
                createGame(BASKETBALL, "PUBLIC", Duration.ofHours(-2), null)
                        .replace("places: null", "groupId: " + groupId));
        recordByHand("SCORE_SET", admin.id());

        assertThat(history(redsCaptain)).containsExactly("SCORE_SET by history-admin null->null won by null note null");
        assertThat(game(bluesCaptain, "first: 1").get("changes")).isNull();
    }

    @Test
    void aLongHistory_costsNoMoreStatementsThanAShortOne() {
        change(redsCaptain, report(3, 1));
        change(admin, LeagueTestFixtures.forfeit(gameId, blues));
        Statements two = StatementCounter.preparedStatements(
                () -> assertThat(history(redsCaptain)).hasSize(2));
        for (Account person : List.of(admin, bluesCaptain, redsCaptain)) {
            recordByHand("RESULT_SENT", person.id());
        }

        Statements five = StatementCounter.preparedStatements(
                () -> assertThat(history(redsCaptain)).hasSize(5));

        assertThat(five.count()).as("%s\n%s", two, five).isEqualTo(two.count());
    }

    private List<String> history(Account viewer) {
        return changes(viewer, "first: 20").stream()
                .map(edge -> map(edge.get("node")))
                .map(change -> "%s by %s %s->%s won by %s note %s"
                        .formatted(
                                change.get("action"),
                                nameIn(change.get("by")),
                                change.get("scoreBefore"),
                                change.get("scoreAfter"),
                                nameIn(change.get("winnerSide")),
                                change.get("note")))
                .toList();
    }

    private static Object nameIn(Object named) {
        return named == null ? null : map(named).get("name");
    }

    private List<Map<String, Object>> changes(Account viewer, String page) {
        return listOf(map(game(viewer, page).get("changes")).get("edges"));
    }

    private Map<String, Object> game(Account viewer, String page) {
        return field(body(viewer, """
                        { game(id: %s) { changes(%s) { edges { cursor node {
                          id action by { name user { id } } changedAt winnerSide { name } scoreBefore scoreAfter note
                        } } } } }
                        """.formatted(gameId, page)), "game");
    }

    private String recordByHand(String action, Long byUserId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO game_change (game_id, action, by_user_id, changed_at)"
                        + " VALUES (?, ?, ?, '2026-04-01T18:00:00Z') RETURNING id",
                String.class,
                Long.valueOf(gameId),
                action,
                byUserId);
    }

    private void object() {
        change(bluesCaptain, "disputeGameResult(input: { gameId: %s, note: \"It was 1:3\" })".formatted(gameId));
    }

    private String report(int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.report(gameId, reds, redsTotal, blues, bluesTotal);
    }

    private static void captains(LeagueTestFixtures leagues, String leagueId, Account person, String teamId) {
        leagues.addMember(leagueId, person.tester(), person.id());
        leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, person.id()), person.id());
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
