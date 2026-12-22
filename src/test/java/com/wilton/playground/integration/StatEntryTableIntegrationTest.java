package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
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
        SCHEDULED_NO_RESULT(GameStatus.SCHEDULED, false, false),
        SCHEDULED_RESULT_REPORTED(GameStatus.SCHEDULED, true, true),
        IN_PROGRESS(GameStatus.IN_PROGRESS, true, true),
        COMPLETE(GameStatus.COMPLETE, true, true),
        FINALIZED(GameStatus.FINALIZED, true, false),
        CANCELLED(GameStatus.CANCELLED, false, false),
        FORFEITED(GameStatus.FORFEITED, false, false);

        private final GameStatus gameStatus;
        private final boolean staffMayEnter;
        private final boolean playerMayEnter;

        Column(GameStatus gameStatus, boolean staffMayEnter, boolean playerMayEnter) {
            this.gameStatus = gameStatus;
            this.staffMayEnter = staffMayEnter;
            this.playerMayEnter = playerMayEnter;
        }

        GameStatus gameStatus() {
            return gameStatus;
        }

        boolean staffMayEnter() {
            return staffMayEnter;
        }

        boolean playerMayEnter() {
            return playerMayEnter;
        }
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester editor;
    private HttpGraphQlTester leagueAdmin;
    private HttpGraphQlTester groupAdmin;
    private HttpGraphQlTester participant;
    private HttpGraphQlTester stranger;
    private Long participantId;
    private Long otherParticipantId;
    private LeagueTestFixtures fixtures;
    private String gameId;

    @BeforeEach
    void setUpScheduledLeagueGame() {
        owner = provisionedTester("set-owner");
        editor = provisionedTester("set-editor");
        leagueAdmin = provisionedTester("set-league-admin");
        groupAdmin = provisionedTester("set-group-admin");
        participant = provisionedTester("set-participant");
        stranger = provisionedTester("set-stranger");
        HttpGraphQlTester otherParticipant = provisionedTester("set-other-participant");
        participantId = getCurrentUserId(participant);
        otherParticipantId = getCurrentUserId(otherParticipant);

        fixtures = new LeagueTestFixtures(owner);
        String orgId = fixtures.createOrganization("Table Org");
        String leagueId = fixtures.createLeague(orgId, "Table League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(leagueAdmin));
        fixtures.addMember(leagueId, participant, participantId);
        fixtures.addMember(leagueId, otherParticipant, otherParticipantId);
        fixtures.addPlayerToTeam(redsId, fixtures.leaguePlayerId(leagueId, participantId));
        fixtures.addPlayerToTeam(bluesId, fixtures.leaguePlayerId(leagueId, otherParticipantId));
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        mutate(
                "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, getCurrentUserId(editor)),
                "AddGameEditorResponse");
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
            assertMayEnterForAnyone(softly, "participant, OPEN", participant, column.playerMayEnter);
            assertMayEnterForAnyone(softly, "stranger, OPEN", stranger, false);

            setStatEntryMode("SELF_REPORT");
            assertMayEnterForAnyone(softly, "participant, SELF_REPORT, other row", participant, false);
            softly.assertThat(outcome(saveAssists(participant, participantId, gameId, 4)))
                    .as("participant, SELF_REPORT, own row: save")
                    .isEqualTo(column.playerMayEnter ? SAVED : REFUSED);
            softly.assertThat(viewerCan(participant, "enterOwnStats"))
                    .as("participant, SELF_REPORT, own row: viewerCan")
                    .isEqualTo(column.playerMayEnter);
            assertMayEnterForAnyone(softly, "stranger, SELF_REPORT", stranger, false);

            setStatEntryMode("MANAGER_ONLY");
            assertMayEnterForAnyone(softly, "participant, MANAGER_ONLY", participant, false);
            softly.assertThat(viewerCan(participant, "enterOwnStats"))
                    .as("participant, MANAGER_ONLY, own row: viewerCan")
                    .isFalse();
        });
    }

    @Test
    void dispute_closesEntryOnAScheduledGame_andKeepsTheStats() {
        driveTo(Column.SCHEDULED_RESULT_REPORTED);
        assertThat(outcome(saveAssists(participant, participantId, gameId, 4))).isEqualTo(SAVED);

        mutate("disputeGameResult(input: { gameId: %s })".formatted(gameId), "DisputeGameResultResponse");

        SoftAssertions.assertSoftly(softly -> {
            assertMayEnterForAnyone(softly, "owner", owner, false);
            assertMayEnterForAnyone(softly, "participant", participant, false);
            softly.assertThat(viewerCan(participant, "enterOwnStats")).isFalse();
        });
        assertThat(jdbcTemplate.queryForList(
                        "select assists from basketball_stats where game_id = ?", Integer.class, Long.valueOf(gameId)))
                .containsExactly(4);
    }

    private void assertMayEnterForAnyone(
            SoftAssertions softly, String role, HttpGraphQlTester tester, boolean expected) {
        softly.assertThat(outcome(saveAssists(tester, otherParticipantId, gameId, 3)))
                .as("%s: save", role)
                .isEqualTo(expected ? SAVED : REFUSED);
        softly.assertThat(viewerCan(tester, "enterStats"))
                .as("%s: viewerCan", role)
                .isEqualTo(expected);
    }

    private boolean viewerCan(HttpGraphQlTester tester, String flag) {
        return tester.document("query { game(id: %s) { viewerCan { %s } } }".formatted(gameId, flag))
                .execute()
                .path("game.viewerCan." + flag)
                .entity(Boolean.class)
                .get();
    }

    private void driveTo(Column column) {
        switch (column) {
            case SCHEDULED_NO_RESULT -> {}
            case SCHEDULED_RESULT_REPORTED ->
                fixtures.reportWithScore(
                        owner,
                        gameId,
                        fixtures.teamInstanceId(gameId, "Reds"),
                        3,
                        fixtures.teamInstanceId(gameId, "Blues"),
                        1);
            case IN_PROGRESS -> mutate("startGame(input: { id: %s })".formatted(gameId), "StartGameResponse");
            case COMPLETE -> {
                driveTo(Column.IN_PROGRESS);
                mutate("endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
            }
            case FINALIZED -> {
                driveTo(Column.COMPLETE);
                mutate("finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");
            }
            case CANCELLED -> mutate("cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
            case FORFEITED ->
                mutate(
                        "forfeitGame(input: { gameId: %s, winnerTeamInstanceId: %s })"
                                .formatted(gameId, fixtures.teamInstanceId(gameId, "Reds")),
                        "ForfeitGameResponse");
        }
    }

    private void moveToAGroupOf(HttpGraphQlTester admin) {
        String groupId = new GroupTestFixtures(admin).createGroup("Table Group");
        jdbcTemplate.update(
                "update game set league_id = null, season_id = null, group_id = ? where id = ?",
                Long.valueOf(groupId),
                Long.valueOf(gameId));
    }

    private void setStatEntryMode(String mode) {
        jdbcTemplate.update("update game set stat_entry_mode = ? where id = ?", mode, Long.valueOf(gameId));
    }

    private void mutate(String mutation, String expectedTypename) {
        String field = mutation.substring(0, mutation.indexOf('('));
        owner.document("mutation { %s { __typename } }".formatted(mutation))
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
