package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.service.GameAction;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class StatEntryTableIntegrationTest extends AbstractIntegrationTest {

    enum Column {
        SCHEDULED(GameStatus.SCHEDULED, false, false),
        RESULT_SENT(GameStatus.COMPLETE, true, true),
        IN_PROGRESS(GameStatus.IN_PROGRESS, true, true),
        COMPLETE(GameStatus.COMPLETE, true, true),
        CONFIRMED(GameStatus.COMPLETE, true, false),
        CANCELLED(GameStatus.CANCELLED, false, false),
        FORFEITED(GameStatus.COMPLETE, false, false);

        private final GameStatus gameStatus;
        private final boolean staffMayEnter;
        private final boolean athleteMayEnter;

        Column(GameStatus gameStatus, boolean staffMayEnter, boolean athleteMayEnter) {
            this.gameStatus = gameStatus;
            this.staffMayEnter = staffMayEnter;
            this.athleteMayEnter = athleteMayEnter;
        }

        GameStatus gameStatus() {
            return gameStatus;
        }

        boolean resultConfirmed() {
            return this == CONFIRMED || this == FORFEITED;
        }

        boolean resultForfeited() {
            return this == FORFEITED;
        }

        boolean staffMayEnter() {
            return staffMayEnter;
        }

        boolean athleteMayEnter() {
            return athleteMayEnter;
        }
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester editor;
    private HttpGraphQlTester leagueAdmin;
    private HttpGraphQlTester groupAdmin;
    private HttpGraphQlTester participant;
    private HttpGraphQlTester otherParticipant;
    private HttpGraphQlTester stranger;
    private Long participantId;
    private Long otherParticipantId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String gameId;

    @BeforeEach
    void setUpScheduledLeagueGame() {
        owner = provisionedTester("set-owner");
        editor = provisionedTester("set-editor");
        leagueAdmin = provisionedTester("set-league-admin");
        groupAdmin = provisionedTester("set-group-admin");
        participant = provisionedTester("set-participant");
        stranger = provisionedTester("set-stranger");
        otherParticipant = provisionedTester("set-other-participant");
        participantId = getCurrentUserId(participant);
        otherParticipantId = getCurrentUserId(otherParticipant);

        fixtures = new LeagueTestFixtures(owner);
        String orgId = fixtures.createOrganization("Table Org");
        leagueId = fixtures.createLeague(orgId, "Table League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, leagueAdmin, getCurrentUserId(leagueAdmin));
        fixtures.addMember(leagueId, participant, participantId);
        fixtures.addMember(leagueId, otherParticipant, otherParticipantId);
        fixtures.addPlayerToTeam(redsId, fixtures.memberId(leagueId, participantId));
        fixtures.addPlayerToTeam(bluesId, fixtures.memberId(leagueId, otherParticipantId));
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        GameRolesByHand.makeEditor(jdbcTemplate, gameId, getCurrentUserId(editor));
    }

    @ParameterizedTest
    @EnumSource(Column.class)
    void peopleWhoRunTheGame(Column column) {
        driveTo(column);

        SoftAssertions.assertSoftly(softly -> {
            assertMayEnterForAnyone(softly, "league admin", leagueAdmin, column.staffMayEnter);
            moveToAGroupOf(groupAdmin);
            assertMayEnterForAnyone(softly, "group admin", groupAdmin, column.staffMayEnter);
            assertMayEnterForAnyone(softly, "owner", owner, column.staffMayEnter);
            assertMayEnterForAnyone(softly, "editor", editor, column.staffMayEnter);
        });
    }

    @ParameterizedTest
    @EnumSource(Column.class)
    void participantsAndEveryoneElse(Column column) {
        driveTo(column);

        SoftAssertions.assertSoftly(softly -> {
            setStatEntryMode("OPEN");
            assertMayEnterForAnyone(softly, "participant, OPEN", participant, column.athleteMayEnter);
            assertMayEnterForAnyone(softly, "stranger, OPEN", stranger, false);

            setStatEntryMode("SELF_REPORT");
            assertMayEnterForAnyone(softly, "participant, SELF_REPORT, other row", participant, false);
            softly.assertThat(outcome(saveAssists(participant, rosters.placeOf(gameId, participantId), gameId, 4)))
                    .as("participant, SELF_REPORT, own row: save")
                    .isEqualTo(column.athleteMayEnter ? SAVED : REFUSED);
            softly.assertThat(can(participant, GameAction.ENTER_OWN_STATS))
                    .as("participant, SELF_REPORT, own row: can")
                    .isEqualTo(column.athleteMayEnter);
            assertMayEnterForAnyone(softly, "stranger, SELF_REPORT", stranger, false);

            setStatEntryMode("MANAGER_ONLY");
            assertMayEnterForAnyone(softly, "participant, MANAGER_ONLY", participant, false);
            softly.assertThat(can(participant, GameAction.ENTER_OWN_STATS))
                    .as("participant, MANAGER_ONLY, own row: can")
                    .isFalse();
        });
    }

    @Test
    void anObjection_closesEntryOnAGameThatWasNeverStarted_andKeepsTheStats() {
        driveTo(Column.RESULT_SENT);
        assertThat(outcome(saveAssists(participant, rosters.placeOf(gameId, participantId), gameId, 4)))
                .isEqualTo(SAVED);

        mutate(
                otherParticipant,
                "disputeGameResult(input: { gameId: %s })".formatted(gameId),
                "DisputeGameResultResponse");

        SoftAssertions.assertSoftly(softly -> {
            assertMayEnterForAnyone(softly, "owner", owner, false);
            assertMayEnterForAnyone(softly, "participant", participant, false);
            softly.assertThat(can(participant, GameAction.ENTER_OWN_STATS)).isFalse();
        });
        assertThat(rosters.statsIn("basketball_stats", gameId))
                .extracting(row -> row.get("assists"))
                .containsExactly(4);
    }

    private void assertMayEnterForAnyone(
            SoftAssertions softly, String role, HttpGraphQlTester tester, boolean expected) {
        softly.assertThat(outcome(saveAssists(tester, rosters.placeOf(gameId, otherParticipantId), gameId, 3)))
                .as("%s: save", role)
                .isEqualTo(expected ? SAVED : REFUSED);
        softly.assertThat(can(tester, GameAction.ENTER_STATS))
                .as("%s: can", role)
                .isEqualTo(expected);
    }

    private boolean can(HttpGraphQlTester tester, GameAction action) {
        return tester.document("query { game(id: %s) { can(action: %s) } }".formatted(gameId, action))
                .execute()
                .path("game.can")
                .entity(Boolean.class)
                .get();
    }

    private void driveTo(Column column) {
        switch (column) {
            case SCHEDULED -> {}
            case RESULT_SENT -> report(participant);
            case IN_PROGRESS -> mutate("startGame(input: { id: %s })".formatted(gameId), "StartGameResponse");
            case COMPLETE -> {
                driveTo(Column.IN_PROGRESS);
                mutate("endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
            }
            case CONFIRMED -> report(owner);
            case CANCELLED -> mutate("cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
            case FORFEITED ->
                mutate(
                        "forfeitGame(input: { gameId: %s, winnerSideId: %s })"
                                .formatted(gameId, fixtures.sideId(gameId, "Reds")),
                        "ForfeitGameResponse");
        }
    }

    private void report(HttpGraphQlTester sender) {
        fixtures.reportWithScore(
                sender, gameId, fixtures.sideId(gameId, "Reds"), 3, fixtures.sideId(gameId, "Blues"), 1);
    }

    private void moveToAGroupOf(HttpGraphQlTester admin) {
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Table Group");
        groups.addMember(groupId, owner, getCurrentUserId(owner));
        groups.addMember(groupId, editor, getCurrentUserId(editor));
        jdbcTemplate.update(
                "update game set season_id = null, kind = null, stat_entry_mode = 'OPEN', group_id = ? where id = ?",
                Long.valueOf(groupId),
                Long.valueOf(gameId));
    }

    private void setStatEntryMode(String mode) {
        mutate(
                "updateLeague(input: { leagueId: %s, statEntryMode: %s })".formatted(leagueId, mode),
                "UpdateLeagueResponse");
    }

    private void mutate(String mutation, String expectedTypename) {
        mutate(owner, mutation, expectedTypename);
    }

    private void mutate(HttpGraphQlTester caller, String mutation, String expectedTypename) {
        String field = mutation.substring(0, mutation.indexOf('('));
        caller.document("mutation { %s { __typename } }".formatted(mutation))
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
