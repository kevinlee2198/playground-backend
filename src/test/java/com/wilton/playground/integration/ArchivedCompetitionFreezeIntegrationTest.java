package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * An archived League's competition can't be changed, through the real controllers, services and Cerbos. A caller
 * authorized for the write gets {@code LeagueArchivedError} whatever the game's state, and nothing is written;
 * everyone else gets the answer an active League gives them. Reporting an issue with a game, leaving and removing a
 * member stay open. An archived Group's player writes answer {@code GroupArchivedError} the same way.
 */
class ArchivedCompetitionFreezeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long homeCaptainId;
    private Long awayCaptainId;
    private Long memberId;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;
    private int competitions;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("acf-admin");
        homeCaptain = provisionedTester("acf-home-captain");
        awayCaptain = provisionedTester("acf-away-captain");
        member = provisionedTester("acf-member");
        stranger = provisionedTester("acf-stranger");
        homeCaptainId = getCurrentUserId(homeCaptain);
        awayCaptainId = getCurrentUserId(awayCaptain);
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
        groups = new GroupTestFixtures(admin);
    }

    // ============================================================================
    // Reporting a result
    // ============================================================================

    @Test
    void report_archived_homeCaptain_returnsLeagueArchivedError_noResultRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(homeCaptain, report(competition.gameId()), "reportGameResult"), competition);
        assertThat(resultRows(competition.gameId())).isZero();
    }

    /** A plain member may report (game_result.yaml grants report to league_member), so learns of the archive. */
    @Test
    void report_member_archived_returnsLeagueArchivedError_noResultRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(member, report(competition.gameId()), "reportGameResult"), competition);
        assertThat(resultRows(competition.gameId())).isZero();
    }

    /** Guard: on an active league the member's report reaches the state checks (no score is entered yet). */
    @Test
    void report_member_activeLeague_reachesTheStateChecks() {
        Competition competition = competition("UNLISTED");

        assertThat(answer(member, report(competition.gameId()), "reportGameResult"))
                .containsEntry("__typename", "ScoreNotEnteredError");
        assertThat(resultRows(competition.gameId())).isZero();
    }

    @Test
    void reportWithScore_archived_admin_returnsLeagueArchivedError_noResultRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(admin, reportWithScore(competition, 90, 80), "reportGameResultWithScore"), competition);
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(maxBasketballScore(competition)).isZero();
    }

    /** Archived precedes the state answers: a confirmed result would otherwise say AlreadyConfirmed. */
    @Test
    void report_archived_finalizedGame_admin_returnsLeagueArchivedError_notAlreadyConfirmed() {
        Competition competition = competition("UNLISTED");
        reportAsHomeCaptain(competition);
        assertThat(answer(awayCaptain, confirm(competition.gameId()), "confirmGameResult"))
                .containsEntry("__typename", "ConfirmGameResultResponse");
        Map<String, Object> confirmedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, report(competition.gameId()), "reportGameResult"), competition);
        assertThat(resultRow(competition.gameId())).isEqualTo(confirmedRow);
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
    }

    /** Guard: a stranger who cannot read the UNLISTED league learns nothing from the archive. */
    @Test
    void report_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(stranger, report(archived.gameId()), "reportGameResult");
        Map<String, Object> activeAnswer = answer(stranger, report(active.gameId()), "reportGameResult");

        assertThat(activeAnswer).containsEntry("__typename", "GameNotFoundError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(resultRows(archived.gameId())).isZero();
    }

    /** Guard: on a PUBLIC league the stranger reads the game and fails the role check, archived or not. */
    @Test
    void report_stranger_publicLeague_sameAnswerForArchivedAndActive() {
        Competition archived = competition("PUBLIC");
        Competition active = competition("PUBLIC");
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(stranger, report(archived.gameId()), "reportGameResult");
        Map<String, Object> activeAnswer = answer(stranger, report(active.gameId()), "reportGameResult");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(resultRows(archived.gameId())).isZero();
    }

    // ============================================================================
    // Confirming, disputing and voiding a result
    // ============================================================================

    @Test
    void confirm_archived_awayCaptain_returnsLeagueArchivedError_resultStaysUnconfirmed() {
        Competition competition = competition("UNLISTED");
        reportAsHomeCaptain(competition);
        Map<String, Object> reportedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(answer(awayCaptain, confirm(competition.gameId()), "confirmGameResult"), competition);
        assertThat(resultRow(competition.gameId())).isEqualTo(reportedRow).containsEntry("confirmed_at", null);
        assertThat(gameStatus(competition.gameId())).isNotEqualTo("FINALIZED");
    }

    @Test
    void confirm_archived_adminForCaptain_returnsLeagueArchivedError() {
        Competition competition = competition("UNLISTED");
        reportAsHomeCaptain(competition);
        Map<String, Object> reportedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, confirm(competition.gameId()), "confirmGameResult"), competition);
        assertThat(resultRow(competition.gameId())).isEqualTo(reportedRow);
        assertThat(gameStatus(competition.gameId())).isNotEqualTo("FINALIZED");
    }

    @Test
    void dispute_archived_awayCaptain_returnsLeagueArchivedError_reportKept() {
        Competition competition = competition("UNLISTED");
        reportAsHomeCaptain(competition);
        Map<String, Object> reportedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(answer(awayCaptain, dispute(competition.gameId()), "disputeGameResult"), competition);
        assertThat(resultRow(competition.gameId())).isEqualTo(reportedRow);
    }

    @Test
    void void_archived_admin_returnsLeagueArchivedError_resultStaysConfirmed_gameStaysFinalized() {
        Competition competition = competition("UNLISTED");
        reportAsHomeCaptain(competition);
        assertThat(answer(awayCaptain, confirm(competition.gameId()), "confirmGameResult"))
                .containsEntry("__typename", "ConfirmGameResultResponse");
        Map<String, Object> confirmedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, voidResult(competition.gameId()), "voidGameResult"), competition);
        assertThat(resultRow(competition.gameId())).isEqualTo(confirmedRow);
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
    }

    /** Guard: confirm is captain or admin only (game_result.yaml), so a plain member never learns of the archive. */
    @Test
    void confirm_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        reportAsHomeCaptain(archived);
        reportAsHomeCaptain(active);
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(member, confirm(archived.gameId()), "confirmGameResult");
        Map<String, Object> activeAnswer = answer(member, confirm(active.gameId()), "confirmGameResult");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(resultRow(archived.gameId())).containsEntry("confirmed_at", null);
    }

    /** Guard: dispute is captain or admin only (game_result.yaml), so a plain member never learns of the archive. */
    @Test
    void dispute_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        reportAsHomeCaptain(archived);
        reportAsHomeCaptain(active);
        Map<String, Object> reportedRow = resultRow(archived.gameId());
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(member, dispute(archived.gameId()), "disputeGameResult");
        Map<String, Object> activeAnswer = answer(member, dispute(active.gameId()), "disputeGameResult");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(resultRow(archived.gameId())).isEqualTo(reportedRow);
    }

    // ============================================================================
    // Scheduling, rescheduling, forfeits and team-instance refreshes
    // ============================================================================

    /** Guard: an unlocked status check gives the same answer; ArchiveCompetitionRaceIntegrationTest pins the lock. */
    @Test
    void createScheduledGame_archived_admin_returnsLeagueArchivedError_noNewGameRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, createScheduledGame(competition), "createScheduledGame"), competition);
        assertThat(gameRows(competition.leagueId())).isOne();
    }

    /** Guard: the batch reaches the same gate through its per-row transaction and answers in the row's result. */
    @Test
    void createScheduledGames_archived_admin_rowReturnsLeagueArchivedError_noGameRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        GraphQlTester.Response response =
                admin.document("""
                        mutation { createScheduledGames(input: { games: [%s] }) {
                          __typename
                          ... on CreateScheduledGamesBatchResponse {
                            results { rowIndex result { __typename ... on Error { message } } }
                          }
                        } }""".formatted(scheduledGameInput(competition))).execute();

        response.path("createScheduledGames.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGamesBatchResponse");
        response.path("createScheduledGames.results").entityList(Object.class).hasSize(1);
        response.path("createScheduledGames.results[0].rowIndex")
                .entity(Integer.class)
                .isEqualTo(0);
        assertLeagueArchived(
                response.path("createScheduledGames.results[0].result")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get(),
                competition);
        assertThat(gameRows(competition.leagueId())).isOne();
    }

    @Test
    void rescheduleGame_archived_admin_returnsLeagueArchivedError_startUnchanged() {
        Competition competition = competition("UNLISTED");
        Timestamp start = startDate(competition.gameId());
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "rescheduleGame(input: { gameId: \"%d\", newStartDate: \"%s\" })"
                                .formatted(competition.gameId(), Instant.now().truncatedTo(ChronoUnit.SECONDS)),
                        "rescheduleGame"),
                competition);
        assertThat(startDate(competition.gameId())).isEqualTo(start);
    }

    @Test
    void forfeitGame_archived_admin_returnsLeagueArchivedError_gameStaysScheduled_noResultRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, forfeit(competition), "forfeitGame"), competition);
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
        assertThat(resultRows(competition.gameId())).isZero();
    }

    /** The team is renamed while the league is active, so a refresh that got through would rename the game's side. */
    @Test
    void refreshTeamInstance_archived_admin_returnsLeagueArchivedError() {
        Competition competition = competition("UNLISTED");
        assertThat(answer(
                        admin,
                        "updateLeagueTeam(input: { teamId: \"%d\", name: \"Renamed\" })"
                                .formatted(competition.homeTeamId()),
                        "updateLeagueTeam"))
                .containsEntry("__typename", "UpdateLeagueTeamResponse");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "refreshTeamInstanceFromTeam(input: { teamInstanceId: \"%d\" })"
                                .formatted(competition.homeTeamInstanceId()),
                        "refreshTeamInstanceFromTeam"),
                competition);
        assertThat(jdbcTemplate.queryForObject(
                        "select name from team_instance where id = ?", String.class, competition.homeTeamInstanceId()))
                .isEqualTo("Home");
    }

    /** Guard: forfeit needs league update, which is admin only, so a plain member never learns of the archive. */
    @Test
    void forfeitGame_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(member, forfeit(archived), "forfeitGame");
        Map<String, Object> activeAnswer = answer(member, forfeit(active), "forfeitGame");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(gameStatus(archived.gameId())).isEqualTo("SCHEDULED");
        assertThat(resultRows(archived.gameId())).isZero();
    }

    // ============================================================================
    // Seasons
    // ============================================================================

    @Test
    void createSeason_archived_admin_returnsLeagueArchivedError_noSeasonRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, createSeason(competition.leagueId()), "createSeason"), competition);
        assertThat(seasonRows(competition.leagueId())).isOne();
    }

    @Test
    void updateSeason_archived_admin_returnsLeagueArchivedError_nameUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "updateSeason(input: { seasonId: \"%d\", name: \"Renamed\" })"
                                .formatted(competition.seasonId()),
                        "updateSeason"),
                competition);
        assertThat(seasonName(competition.seasonId())).isEqualTo("Spring");
    }

    /** The archive completed the season (PD-3), so the refused call is a reopen. */
    @Test
    void setSeasonStatus_archived_admin_returnsLeagueArchivedError_statusUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "setSeasonStatus(input: { seasonId: \"%d\", status: ACTIVE })"
                                .formatted(competition.seasonId()),
                        "setSeasonStatus"),
                competition);
        assertThat(seasonStatus(competition.seasonId())).isEqualTo("COMPLETED");
    }

    /** A delete that got through would remove the season and set its games' season to null. */
    @Test
    void deleteSeason_archived_admin_returnsLeagueArchivedError_gamesKeepTheirSeason() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(admin, "deleteSeason(seasonId: \"%d\")".formatted(competition.seasonId()), "deleteSeason"),
                competition);
        assertThat(seasonRows(competition.leagueId())).isOne();
        assertThat(jdbcTemplate.queryForObject(
                        "select season_id from game where id = ?", Long.class, competition.gameId()))
                .isEqualTo(competition.seasonId());
    }

    /** Guard: season writes are admin only (season.yaml), so a plain member never learns of the archive. */
    @Test
    void createSeason_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(member, createSeason(archived.leagueId()), "createSeason");
        Map<String, Object> activeAnswer = answer(member, createSeason(active.leagueId()), "createSeason");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(seasonRows(archived.leagueId())).isOne();
    }

    // ============================================================================
    // Teams
    // ============================================================================

    @Test
    void createLeagueTeam_archived_admin_returnsLeagueArchivedError_noTeamRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, createTeam(competition.seasonId()), "createLeagueTeam"), competition);
        assertThat(teamRows(competition.seasonId())).isEqualTo(2);
    }

    @Test
    void updateLeagueTeam_archived_admin_returnsLeagueArchivedError_nameUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "updateLeagueTeam(input: { teamId: \"%d\", name: \"Renamed\" })"
                                .formatted(competition.homeTeamId()),
                        "updateLeagueTeam"),
                competition);
        assertThat(teamName(competition.homeTeamId())).isEqualTo("Home");
    }

    /** A clear that got through would leave Home without a captain. */
    @Test
    void setLeagueTeamCaptain_archived_admin_returnsLeagueArchivedError_captainUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "setLeagueTeamCaptain(input: { teamId: \"%d\", captainUserId: null })"
                                .formatted(competition.homeTeamId()),
                        "setLeagueTeamCaptain"),
                competition);
        assertThat(captainUserId(competition.homeTeamId())).isEqualTo(homeCaptainId);
    }

    /** Home is in the game, so a delete that got through would soft-archive it. */
    @Test
    void deleteLeagueTeam_archived_admin_returnsLeagueArchivedError_teamStays() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "deleteLeagueTeam(teamId: \"%d\")".formatted(competition.homeTeamId()),
                        "deleteLeagueTeam"),
                competition);
        assertThat(teamArchivedAt(competition.homeTeamId())).isNull();
    }

    @Test
    void copyTeams_archived_admin_returnsLeagueArchivedError_noTeamRow() {
        Competition competition = competition("UNLISTED");
        Long nextSeasonId =
                Long.parseLong(leagues.createSeason(competition.leagueId().toString()));
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "copyTeamsFromPreviousSeason(input: { sourceSeasonId: \"%d\", targetSeasonId: \"%d\" })"
                                .formatted(competition.seasonId(), nextSeasonId),
                        "copyTeamsFromPreviousSeason"),
                competition);
        assertThat(teamRows(nextSeasonId)).isZero();
    }

    /** Guard: team writes are admin only (league_team.yaml), so a plain member never learns of the archive. */
    @Test
    void createLeagueTeam_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(member, createTeam(archived.seasonId()), "createLeagueTeam");
        Map<String, Object> activeAnswer = answer(member, createTeam(active.seasonId()), "createLeagueTeam");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(teamRows(archived.seasonId())).isEqualTo(2);
    }

    // ============================================================================
    // Players
    // ============================================================================

    @Test
    void createLeaguePlaceholderPlayer_archived_admin_returnsLeagueArchivedError_noPlayerRow() {
        Competition competition = competition("UNLISTED");
        int playersBefore = playerRows(competition.leagueId());
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(admin, createPlaceholder(competition.leagueId()), "createLeaguePlaceholderPlayer"), competition);
        assertThat(playerRows(competition.leagueId())).isEqualTo(playersBefore);
    }

    /** Home is in the game, so deleting it soft-archives it; the league's archived answer still comes first. */
    @Test
    void addPlayerToTeam_archivedLeagueAndTeam_returnsLeagueArchivedError_notArchivedTeamError() {
        Competition competition = competition("UNLISTED");
        assertThat(answer(
                        admin,
                        "deleteLeagueTeam(teamId: \"%d\")".formatted(competition.homeTeamId()),
                        "deleteLeagueTeam"))
                .containsEntry("__typename", "ArchivedLeagueTeamResponse");
        String homeCaptainPlayerId =
                leagues.leaguePlayerId(competition.leagueId().toString(), homeCaptainId);
        String memberPlayerId = leagues.leaguePlayerId(competition.leagueId().toString(), memberId);
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "addLeaguePlayerToTeam(input: { teamId: \"%d\", playerId: \"%s\" })"
                                .formatted(competition.homeTeamId(), memberPlayerId),
                        "addLeaguePlayerToTeam"),
                competition);
        assertThat(activeRosterPlayerIds(competition.homeTeamId()))
                .containsExactly(Long.parseLong(homeCaptainPlayerId));
    }

    /** A swap that got through would take the home captain off Home and roster the member instead. */
    @Test
    void swapLeagueTeamPlayer_archived_admin_returnsLeagueArchivedError_rosterUnchanged() {
        Competition competition = competition("UNLISTED");
        String homeCaptainPlayerId =
                leagues.leaguePlayerId(competition.leagueId().toString(), homeCaptainId);
        String memberPlayerId = leagues.leaguePlayerId(competition.leagueId().toString(), memberId);
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "swapLeagueTeamPlayer(input: { teamId: \"%d\", fromPlayerId: \"%s\", toPlayerId: \"%s\" })"
                                .formatted(competition.homeTeamId(), homeCaptainPlayerId, memberPlayerId),
                        "swapLeagueTeamPlayer"),
                competition);
        assertThat(activeRosterPlayerIds(competition.homeTeamId()))
                .containsExactly(Long.parseLong(homeCaptainPlayerId));
    }

    /** A removal that got through would also take the home captain off Home's roster. */
    @Test
    void removeLeaguePlayer_archived_admin_returnsLeagueArchivedError_playerStaysActive() {
        Competition competition = competition("UNLISTED");
        String homeCaptainPlayerId =
                leagues.leaguePlayerId(competition.leagueId().toString(), homeCaptainId);
        archive(competition.leagueId());

        assertLeagueArchived(
                answer(
                        admin,
                        "removeLeaguePlayer(input: { playerId: \"%s\" })".formatted(homeCaptainPlayerId),
                        "removeLeaguePlayer"),
                competition);
        assertThat(playerStatus(competition.leagueId(), homeCaptainId)).isEqualTo("ACTIVE");
        assertThat(activeRosterPlayerIds(competition.homeTeamId()))
                .containsExactly(Long.parseLong(homeCaptainPlayerId));
    }

    /** Guard: player writes are admin only (league_player.yaml), so a plain member never learns of the archive. */
    @Test
    void createLeaguePlaceholderPlayer_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        int playersBefore = playerRows(archived.leagueId());
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer =
                answer(member, createPlaceholder(archived.leagueId()), "createLeaguePlaceholderPlayer");
        Map<String, Object> activeAnswer =
                answer(member, createPlaceholder(active.leagueId()), "createLeaguePlaceholderPlayer");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(playerRows(archived.leagueId())).isEqualTo(playersBefore);
    }

    // ============================================================================
    // Group players
    // ============================================================================

    @Test
    void createGroupPlaceholderPlayer_archivedGroup_admin_returnsGroupArchivedError_noRow() {
        String groupId = groups.createGroup("Pickup");
        archiveGroup(groupId);

        assertGroupArchived(answer(admin, createGroupPlaceholder(groupId), "createGroupPlaceholderPlayer"), groupId);
        assertThat(groupPlayerRows(groupId)).isZero();
    }

    @Test
    void removeGroupPlayer_archivedGroup_admin_returnsGroupArchivedError_playerStaysActive() {
        String groupId = groups.createGroup("Pickup");
        String playerId = groups.createPlaceholderPlayer(groupId, "Ringer");
        archiveGroup(groupId);

        assertGroupArchived(
                answer(
                        admin,
                        "removeGroupPlayer(input: { playerId: \"%s\" })".formatted(playerId),
                        "removeGroupPlayer"),
                groupId);
        assertThat(jdbcTemplate.queryForObject(
                        "select status from group_player where id = ?", String.class, Long.parseLong(playerId)))
                .isEqualTo("ACTIVE");
    }

    /** Guard: group player writes are admin only (group_player.yaml), so a plain member never learns of the archive. */
    @Test
    void createGroupPlaceholderPlayer_member_sameAnswerForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Pickup");
        String activeGroupId = groups.createGroup("Runs");
        groups.addGroupMember(archivedGroupId, memberId);
        groups.addGroupMember(activeGroupId, memberId);
        archiveGroup(archivedGroupId);

        Map<String, Object> archivedAnswer =
                answer(member, createGroupPlaceholder(archivedGroupId), "createGroupPlaceholderPlayer");
        Map<String, Object> activeAnswer =
                answer(member, createGroupPlaceholder(activeGroupId), "createGroupPlaceholderPlayer");

        assertThat(activeAnswer).containsEntry("__typename", "InsufficientGroupRoleError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(groupPlayerRows(archivedGroupId)).isZero();
    }

    // ============================================================================
    // What stays open
    // ============================================================================

    /** Guard (R2): leaving clears the leaver's captaincy directly, never through the gated setLeagueTeamCaptain. */
    @Test
    void archivedLeague_captainLeaves_succeeds_andCaptaincyIsCleared() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(answer(
                        homeCaptain, "leaveLeague(leagueId: \"%d\")".formatted(competition.leagueId()), "leaveLeague"))
                .containsEntry("__typename", "LeaveLeagueResponse");
        assertThat(captainUserId(competition.homeTeamId())).isNull();
        assertThat(departureReason(competition.leagueId(), homeCaptainId)).isEqualTo("LEFT");
        assertThat(playerStatus(competition.leagueId(), homeCaptainId)).isEqualTo("ACTIVE");
    }

    /** Guard (R2): the removed member is the Away captain, so removal clears a captaincy too. */
    @Test
    void archivedLeague_adminRemovesMember_succeeds() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(answer(
                        admin,
                        "removeLeagueMember(input: { leagueId: \"%d\", userId: \"%d\" })"
                                .formatted(competition.leagueId(), awayCaptainId),
                        "removeLeagueMember"))
                .containsEntry("__typename", "RemoveLeagueMemberResponse");
        assertThat(departureReason(competition.leagueId(), awayCaptainId)).isEqualTo("REMOVED");
        assertThat(captainUserId(competition.awayTeamId())).isNull();
        assertThat(playerStatus(competition.leagueId(), awayCaptainId)).isEqualTo("ACTIVE");
    }

    /** Guard: reporting an issue with a game is not a competition write. */
    @Test
    void reportGameIssue_archivedLeague_member_stillSucceeds() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(answer(
                        member,
                        "reportGameIssue(input: { gameId: \"%d\", concernType: INCORRECT_SCORE })"
                                .formatted(competition.gameId()),
                        "reportGameIssue"))
                .containsEntry("__typename", "ReportGameIssueResponse");
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /** The ids of one competition: a league, its season, teams Home and Away, and one game between them. */
    private record Competition(
            Long leagueId,
            Long seasonId,
            Long homeTeamId,
            Long awayTeamId,
            Long gameId,
            Long homeTeamInstanceId,
            Long awayTeamInstanceId) {}

    /**
     * A league of {@code visibility} with one season and teams Home and Away, each captained and rostered by its
     * captain, {@code member} added with no role, and one PUBLIC game between them, SCHEDULED and started a day ago.
     */
    private Competition competition(String visibility) {
        String name = "Freeze " + ++competitions;
        String leagueId = leagues.createLeague(leagues.createOrganization(name + " Org"), name, visibility);
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, homeCaptain, homeCaptainId);
        leagues.rosterAndCaptain(homeTeamId, leagues.leaguePlayerId(leagueId, homeCaptainId), homeCaptainId);
        leagues.addMember(leagueId, awayCaptain, awayCaptainId);
        leagues.rosterAndCaptain(awayTeamId, leagues.leaguePlayerId(leagueId, awayCaptainId), awayCaptainId);
        leagues.addMember(leagueId, member, memberId);
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                homeTeamId,
                awayTeamId,
                "PUBLIC",
                Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        return new Competition(
                Long.parseLong(leagueId),
                Long.parseLong(seasonId),
                Long.parseLong(homeTeamId),
                Long.parseLong(awayTeamId),
                Long.parseLong(gameId),
                Long.parseLong(leagues.teamInstanceId(gameId, "Home")),
                Long.parseLong(leagues.teamInstanceId(gameId, "Away")));
    }

    private void archive(Long leagueId) {
        assertThat(answer(admin, "archiveLeague(leagueId: \"%d\")".formatted(leagueId), "archiveLeague"))
                .containsEntry("__typename", "ArchiveLeagueResponse");
    }

    /**
     * Runs {@code call} as a mutation and returns its answer: the {@code __typename}, and the {@code message} when
     * it is an error. Selected through the {@code Error} interface, so the document is valid for every union.
     */
    private Map<String, Object> answer(HttpGraphQlTester caller, String call, String field) {
        return caller.document("mutation { " + call + " { __typename ... on Error { message } } }")
                .execute()
                .path(field)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    /** The answer with every id in its message masked, to compare answers about two different competitions. */
    private static Map<String, Object> withoutIds(Map<String, Object> answer) {
        Map<String, Object> masked = new HashMap<>(answer);
        masked.computeIfPresent("message", (key, message) -> ((String) message).replaceAll("\\d+", "#"));
        return masked;
    }

    private static void assertLeagueArchived(Map<String, Object> answer, Competition competition) {
        assertThat(answer)
                .containsEntry("__typename", "LeagueArchivedError")
                .containsEntry("message", "League " + competition.leagueId() + " is archived");
    }

    private static String report(Long gameId) {
        return "reportGameResult(input: { gameId: \"%d\" })".formatted(gameId);
    }

    private static String confirm(Long gameId) {
        return "confirmGameResult(input: { gameId: \"%d\" })".formatted(gameId);
    }

    private static String dispute(Long gameId) {
        return "disputeGameResult(input: { gameId: \"%d\", note: \"Wrong score\" })".formatted(gameId);
    }

    private static String voidResult(Long gameId) {
        return "voidGameResult(input: { gameId: \"%d\", reason: \"Wrong score\" })".formatted(gameId);
    }

    /** Home 90, Away 80, reported by the home captain while the league is active. */
    private void reportAsHomeCaptain(Competition competition) {
        leagues.reportWithScore(
                homeCaptain,
                competition.gameId().toString(),
                competition.homeTeamInstanceId().toString(),
                90,
                competition.awayTeamInstanceId().toString(),
                80);
    }

    private static String reportWithScore(Competition competition, int home, int away) {
        return """
                reportGameResultWithScore(input: {
                  gameId: "%d",
                  scores: { basketball: { teamScores: [
                    { teamInstanceId: "%d", value: %d },
                    { teamInstanceId: "%d", value: %d }
                  ] } }
                })""".formatted(
                competition.gameId(), competition.homeTeamInstanceId(), home, competition.awayTeamInstanceId(), away);
    }

    /** Another game between the competition's teams, starting in three days. */
    private static String createScheduledGame(Competition competition) {
        return "createScheduledGame(input: %s)".formatted(scheduledGameInput(competition));
    }

    /** The input of another game between the competition's teams, starting in three days. */
    private static String scheduledGameInput(Competition competition) {
        return """
                {
                  leagueId: "%d", seasonId: "%d", homeTeamId: "%d", awayTeamId: "%d",
                  startDate: "%s", visibility: PUBLIC
                }""".formatted(
                        competition.leagueId(),
                        competition.seasonId(),
                        competition.homeTeamId(),
                        competition.awayTeamId(),
                        Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    /** A forfeit won by Home. */
    private static String forfeit(Competition competition) {
        return "forfeitGame(input: { gameId: \"%d\", winnerTeamInstanceId: \"%d\" })"
                .formatted(competition.gameId(), competition.homeTeamInstanceId());
    }

    /** Another season of the league, named Autumn. */
    private static String createSeason(Long leagueId) {
        return "createSeason(input: { leagueId: \"%d\", name: \"Autumn\" })".formatted(leagueId);
    }

    /** A third team in the season, named Third. */
    private static String createTeam(Long seasonId) {
        return "createLeagueTeam(input: { seasonId: \"%d\", name: \"Third\" })".formatted(seasonId);
    }

    /** A placeholder player named Ghost in the league. */
    private static String createPlaceholder(Long leagueId) {
        return "createLeaguePlaceholderPlayer(input: { leagueId: \"%d\", displayName: \"Ghost\" })".formatted(leagueId);
    }

    private void archiveGroup(String groupId) {
        assertThat(answer(admin, "archiveGroup(groupId: \"%s\")".formatted(groupId), "archiveGroup"))
                .containsEntry("__typename", "ArchiveGroupResponse");
    }

    private static void assertGroupArchived(Map<String, Object> answer, String groupId) {
        assertThat(answer)
                .containsEntry("__typename", "GroupArchivedError")
                .containsEntry("message", "Group " + groupId + " is archived");
    }

    /** A placeholder player named Ringer in the group. */
    private static String createGroupPlaceholder(String groupId) {
        return "createGroupPlaceholderPlayer(input: { groupId: \"%s\", displayName: \"Ringer\" })".formatted(groupId);
    }

    private int resultRows(Long gameId) {
        return jdbcTemplate.queryForObject("select count(*) from game_result where id = ?", Integer.class, gameId);
    }

    private Map<String, Object> resultRow(Long gameId) {
        return jdbcTemplate.queryForMap(
                "select reported_by_id, reported_at, confirmed_by_id, confirmed_at from game_result where id = ?",
                gameId);
    }

    private int maxBasketballScore(Competition competition) {
        return jdbcTemplate.queryForObject(
                "select coalesce(max(score), 0) from basketball_team_metadata where team_instance_id in (?, ?)",
                Integer.class,
                competition.homeTeamInstanceId(),
                competition.awayTeamInstanceId());
    }

    private String gameStatus(Long gameId) {
        return jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, gameId);
    }

    private int gameRows(Long leagueId) {
        return jdbcTemplate.queryForObject("select count(*) from game where league_id = ?", Integer.class, leagueId);
    }

    private Timestamp startDate(Long gameId) {
        return jdbcTemplate.queryForObject("select start_date from game where id = ?", Timestamp.class, gameId);
    }

    private int seasonRows(Long leagueId) {
        return jdbcTemplate.queryForObject("select count(*) from season where league_id = ?", Integer.class, leagueId);
    }

    private String seasonName(Long seasonId) {
        return jdbcTemplate.queryForObject("select name from season where id = ?", String.class, seasonId);
    }

    private String seasonStatus(Long seasonId) {
        return jdbcTemplate.queryForObject("select status from season where id = ?", String.class, seasonId);
    }

    private int teamRows(Long seasonId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_team where season_id = ?", Integer.class, seasonId);
    }

    private String teamName(Long teamId) {
        return jdbcTemplate.queryForObject("select name from league_team where id = ?", String.class, teamId);
    }

    private Timestamp teamArchivedAt(Long teamId) {
        return jdbcTemplate.queryForObject("select archived_at from league_team where id = ?", Timestamp.class, teamId);
    }

    private Long captainUserId(Long teamId) {
        return jdbcTemplate.queryForObject("select captain_user_id from league_team where id = ?", Long.class, teamId);
    }

    private int playerRows(Long leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_player where league_id = ?", Integer.class, leagueId);
    }

    /** The status of the user's one league_player row in the league. */
    private String playerStatus(Long leagueId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select status from league_player where league_id = ? and user_id = ?", String.class, leagueId, userId);
    }

    private List<Long> activeRosterPlayerIds(Long teamId) {
        return jdbcTemplate.queryForList(
                "select player_id from league_team_roster where team_id = ? and removed_at is null order by player_id",
                Long.class,
                teamId);
    }

    private int groupPlayerRows(String groupId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from group_player where group_id = ?", Integer.class, Long.parseLong(groupId));
    }

    /** The departure reason of the user's one membership row, null while they are still a member. */
    private String departureReason(Long leagueId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select departure_reason from league_membership where league_id = ? and user_id = ?",
                String.class,
                leagueId,
                userId);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
