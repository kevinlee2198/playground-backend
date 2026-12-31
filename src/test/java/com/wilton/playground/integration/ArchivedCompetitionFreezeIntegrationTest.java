package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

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

    @Test
    void report_archived_homeCaptain_isRefused_andNothingIsWritten() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(answer(homeCaptain, report(competition), "reportGameResult"))
                .containsEntry("__typename", "RefusedError");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(scoreRows(competition)).isZero();
    }

    @Test
    void report_archived_member_isRefused_andNothingIsWritten() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(answer(member, report(competition), "reportGameResult")).containsEntry("__typename", "RefusedError");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(scoreRows(competition)).isZero();
    }

    @Test
    void report_member_activeLeague_isRefused_andACaptainsReportIsTaken() {
        Competition competition = competition("UNLISTED");

        assertThat(answer(member, report(competition), "reportGameResult")).containsEntry("__typename", "RefusedError");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(scoreRows(competition)).isZero();

        reportAsHomeCaptain(competition);
        assertThat(resultRows(competition.gameId())).isOne();
    }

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

    @Test
    void createScheduledGame_archived_admin_returnsLeagueArchivedError_noNewGameRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, createScheduledGame(competition), "createScheduledGame"), competition);
        assertThat(gameRows(competition.leagueId())).isOne();
    }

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
    void forfeitGame_archived_admin_returnsLeagueArchivedError_gameStaysScheduled_noResultRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertLeagueArchived(answer(admin, forfeit(competition), "forfeitGame"), competition);
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
        assertThat(resultRows(competition.gameId())).isZero();
    }

    @Test
    void refreshSide_archived_admin_returnsLeagueArchivedError() {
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
                        "refreshSideFromTeam(input: { sideId: \"%d\" })".formatted(competition.homeSideId()),
                        "refreshSideFromTeam"),
                competition);
        assertThat(rosters.nameOfTeam(competition.homeSideId())).isEqualTo("Home");
    }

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

    @Test
    void createSeason_archived_admin_isRefused_noSeasonRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertRefused(answer(admin, createSeason(competition.leagueId()), "createSeason"));
        assertThat(seasonRows(competition.leagueId())).isEqualTo(2);
    }

    @Test
    void updateSeason_archived_admin_isRefused_nameUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertRefused(answer(
                admin,
                "updateSeason(input: { seasonId: \"%d\", name: \"Renamed\" })".formatted(competition.seasonId()),
                "updateSeason"));
        assertThat(seasonName(competition.seasonId())).isEqualTo("Spring");
    }

    @Test
    void setSeasonStatus_archived_admin_isRefused_statusUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertRefused(answer(
                admin,
                "setSeasonStatus(input: { seasonId: \"%d\", status: ACTIVE })".formatted(competition.seasonId()),
                "setSeasonStatus"));
        assertThat(seasonStatus(competition.seasonId())).isEqualTo("COMPLETED");
    }

    @Test
    void deleteSeason_archived_admin_isRefused_gamesKeepTheirSeason() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertRefused(
                answer(admin, "deleteSeason(seasonId: \"%d\")".formatted(competition.seasonId()), "deleteSeason"));
        assertThat(seasonRows(competition.leagueId())).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                        "select season_id from game where id = ?", Long.class, competition.gameId()))
                .isEqualTo(competition.seasonId());
    }

    @Test
    void createSeason_member_isRefused_archivedOrActive() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        assertRefused(answer(member, createSeason(archived.leagueId()), "createSeason"));
        assertRefused(answer(member, createSeason(active.leagueId()), "createSeason"));
        assertThat(seasonRows(archived.leagueId())).isEqualTo(2);
        assertThat(seasonRows(active.leagueId())).isEqualTo(2);
    }

    @Test
    void theTeamsOfAnArchivedLeague_stayAsTheyAre_alsoForAnAdmin() {
        Competition competition = competition("UNLISTED");
        String league = competition.leagueId().toString();
        String homeTeam = competition.homeTeamId().toString();
        String nextSeason = leagues.createSeason(league);
        String captain = leagues.addPlayerToTeam(homeTeam, leagues.memberId(league, homeCaptainId));
        String other = leagues.addPlayerToTeam(homeTeam, leagues.memberId(league, memberId));
        archive(competition.leagueId());

        assertRefused(answer(admin, createTeam(competition.seasonId()), "createLeagueTeam"));
        assertRefused(answer(
                admin,
                "updateLeagueTeam(input: { teamId: %s, name: \"Renamed\" })".formatted(homeTeam),
                "updateLeagueTeam"));
        assertRefused(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(homeTeam), "deleteLeagueTeam"));
        assertRefused(answer(
                admin,
                "copyTeams(fromSeasonId: %d, toSeasonId: %s)".formatted(competition.seasonId(), nextSeason),
                "copyTeams"));
        assertRefused(answer(admin, "setLeagueTeamCaptain(teamPlayerId: %s)".formatted(other), "setLeagueTeamCaptain"));
        assertRefused(answer(admin, "removeTeamPlayer(teamPlayerId: %s)".formatted(other), "removeTeamPlayer"));
        assertRefused(answer(
                admin,
                "moveTeamPlayer(teamPlayerId: %s, teamId: %d)".formatted(other, competition.awayTeamId()),
                "moveTeamPlayer"));
        assertRefused(answer(
                admin,
                LeagueTestFixtures.addTeamPlayerCall(homeTeam, "name: \"Ghost\"", UUID.randomUUID()),
                "addTeamPlayer"));

        assertThat(teamRows(competition.seasonId())).isEqualTo(2);
        assertThat(teamRows(Long.valueOf(nextSeason))).isZero();
        assertThat(teamName(competition.homeTeamId())).isEqualTo("Home");
        assertThat(teamArchivedAt(competition.homeTeamId())).isNull();
        assertThat(captainOf(competition.homeTeamId())).containsExactly(Long.valueOf(captain));
        assertThat(peopleOnTeam(competition.homeTeamId())).isEqualTo(2);
    }

    @Test
    void addMember_archivedLeague_isRefused_noRow() {
        Competition competition = competition("UNLISTED");
        int membersBefore = memberRows(competition.leagueId());
        archive(competition.leagueId());

        assertRefused(answer(
                admin,
                MemberTestFixtures.add("leagueId", competition.leagueId().toString(), "Ghost", UUID.randomUUID()),
                "addMember"));
        assertThat(memberRows(competition.leagueId())).isEqualTo(membersBefore);
    }

    @Test
    void renameMember_archivedLeague_isRefused_nameStays() {
        Competition competition = competition("UNLISTED");
        String ghost = leagues.addTypedName(competition.leagueId().toString(), "Ghost");
        archive(competition.leagueId());

        assertRefused(answer(admin, MemberTestFixtures.rename(ghost, "Spook"), "renameMember"));
        assertThat(nameOfMember(ghost)).isEqualTo("Ghost");
    }

    @Test
    void removeMember_archivedLeague_stillTakesATypedNameOut() {
        Competition competition = competition("UNLISTED");
        String ghost = leagues.addTypedName(competition.leagueId().toString(), "Ghost");
        archive(competition.leagueId());

        MemberTestFixtures.does(admin, MemberTestFixtures.remove(ghost));
    }

    @Test
    void anArchivedTeam_takesNobodyAndKeepsItsName() {
        Competition competition = competition("UNLISTED");
        String homeTeam = competition.homeTeamId().toString();
        assertThat(answer(admin, "deleteLeagueTeam(teamId: %s)".formatted(homeTeam), "deleteLeagueTeam"))
                .containsEntry("__typename", "ArchivedLeagueTeamResponse");
        String other = leagues.memberId(competition.leagueId().toString(), memberId);

        assertRefused(answer(
                admin,
                LeagueTestFixtures.addTeamPlayerCall(homeTeam, "memberId: " + other, UUID.randomUUID()),
                "addTeamPlayer"));
        assertRefused(answer(
                admin,
                "updateLeagueTeam(input: { teamId: %s, name: \"Renamed\" })".formatted(homeTeam),
                "updateLeagueTeam"));
        assertThat(peopleOnTeam(competition.homeTeamId())).isOne();
        assertThat(teamName(competition.homeTeamId())).isEqualTo("Home");
    }

    @Test
    void addAndRenameMember_archivedGroup_areRefused() {
        String groupId = groups.createGroup("Pickup");
        String ringer = groups.addTypedName(groupId, "Ringer");
        int membersBefore = memberRows(Long.valueOf(groupId));
        archiveGroup(groupId);

        assertRefused(answer(admin, MemberTestFixtures.add("groupId", groupId, "Sub", UUID.randomUUID()), "addMember"));
        assertRefused(answer(admin, MemberTestFixtures.rename(ringer, "Sub"), "renameMember"));
        assertThat(memberRows(Long.valueOf(groupId))).isEqualTo(membersBefore);
        assertThat(nameOfMember(ringer)).isEqualTo("Ringer");
    }

    @Test
    void archivedLeague_captainLeaves_succeeds_andCaptaincyIsCleared() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        MemberTestFixtures.does(
                homeCaptain,
                MemberTestFixtures.leave("leagueId", competition.leagueId().toString()));
        assertThat(captainOf(competition.homeTeamId())).isEmpty();
        assertThat(membershipRows.howItEnded(competition.leagueId(), homeCaptainId))
                .isEqualTo("LEFT");
        assertThat(peopleOnTeam(competition.homeTeamId())).isZero();
    }

    @Test
    void archivedLeague_adminRemovesMember_succeeds() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        new LeagueTestFixtures(admin).removeMember(competition.leagueId().toString(), awayCaptainId);
        assertThat(membershipRows.howItEnded(competition.leagueId(), awayCaptainId))
                .isEqualTo("REMOVED");
        assertThat(captainOf(competition.awayTeamId())).isEmpty();
        assertThat(peopleOnTeam(competition.awayTeamId())).isZero();
    }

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

    private record Competition(
            Long leagueId,
            Long seasonId,
            Long homeTeamId,
            Long awayTeamId,
            Long gameId,
            Long homeSideId,
            Long awaySideId) {}

    private Competition competition(String visibility) {
        String name = "Freeze " + ++competitions;
        String leagueId = leagues.createLeague(leagues.createOrganization(name + " Org"), name, visibility);
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, homeCaptain, homeCaptainId);
        leagues.rosterAndCaptain(homeTeamId, leagues.memberId(leagueId, homeCaptainId), homeCaptainId);
        leagues.addMember(leagueId, awayCaptain, awayCaptainId);
        leagues.rosterAndCaptain(awayTeamId, leagues.memberId(leagueId, awayCaptainId), awayCaptainId);
        leagues.addMember(leagueId, member, memberId);
        String gameId = leagues.scheduleGame(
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
                Long.parseLong(leagues.sideId(gameId, "Home")),
                Long.parseLong(leagues.sideId(gameId, "Away")));
    }

    private void archive(Long leagueId) {
        assertThat(answer(admin, "archiveLeague(leagueId: \"%d\")".formatted(leagueId), "archiveLeague"))
                .containsEntry("__typename", "ArchiveLeagueResponse");
    }

    private Map<String, Object> answer(HttpGraphQlTester caller, String call, String field) {
        return caller.document("mutation { " + call + " { __typename ... on Error { message } } }")
                .execute()
                .path(field)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private static Map<String, Object> withoutIds(Map<String, Object> answer) {
        Map<String, Object> masked = new HashMap<>(answer);
        masked.computeIfPresent("message", (key, message) -> ((String) message).replaceAll("\\d+", "#"));
        return masked;
    }

    private static void assertRefused(Map<String, Object> answer) {
        assertThat(answer).containsEntry("__typename", "RefusedError");
    }

    private static void assertLeagueArchived(Map<String, Object> answer, Competition competition) {
        assertThat(answer)
                .containsEntry("__typename", "LeagueArchivedError")
                .containsEntry("message", "League " + competition.leagueId() + " is archived");
    }

    private static String report(Competition competition) {
        return LeagueTestFixtures.report(
                competition.gameId(), competition.homeSideId(), 90, competition.awaySideId(), 80);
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

    private void reportAsHomeCaptain(Competition competition) {
        leagues.reportWithScore(
                homeCaptain,
                competition.gameId().toString(),
                competition.homeSideId().toString(),
                90,
                competition.awaySideId().toString(),
                80);
    }

    private static String createScheduledGame(Competition competition) {
        return "createScheduledGame(input: %s)".formatted(scheduledGameInput(competition));
    }

    private static String scheduledGameInput(Competition competition) {
        return """
                {
                  seasonId: "%d", homeTeamId: "%d", awayTeamId: "%d",
                  localStart: "%s", visibility: PUBLIC
                }""".formatted(
                        competition.seasonId(),
                        competition.homeTeamId(),
                        competition.awayTeamId(),
                        LocalDateTime.now().plusDays(3));
    }

    private static String forfeit(Competition competition) {
        return "forfeitGame(input: { gameId: \"%d\", winnerSideId: \"%d\" })"
                .formatted(competition.gameId(), competition.homeSideId());
    }

    private static String createSeason(Long leagueId) {
        return "createSeason(input: { requestId: \"%s\", leagueId: \"%d\", name: \"Autumn\" })"
                .formatted(UUID.randomUUID(), leagueId);
    }

    private static String createTeam(Long seasonId) {
        return LeagueTestFixtures.createTeamCall(seasonId.toString(), "Third", UUID.randomUUID());
    }

    private void archiveGroup(String groupId) {
        assertThat(answer(admin, "archiveGroup(groupId: \"%s\")".formatted(groupId), "archiveGroup"))
                .containsEntry("__typename", "ArchiveGroupResponse");
    }

    private int resultRows(Long gameId) {
        return jdbcTemplate.queryForObject("select count(*) from game_result where id = ?", Integer.class, gameId);
    }

    private Map<String, Object> resultRow(Long gameId) {
        return jdbcTemplate.queryForMap(
                "select reported_by_id, reported_at, confirmed_by_id, confirmed_at from game_result where id = ?",
                gameId);
    }

    private int scoreRows(Competition competition) {
        return rosters.pointsOfTeams(competition.homeSideId(), competition.awaySideId())
                .size();
    }

    private String gameStatus(Long gameId) {
        return jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, gameId);
    }

    private int gameRows(Long leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game where season_id in (select id from season where league_id = ?)",
                Integer.class,
                leagueId);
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

    private List<Long> captainOf(Long teamId) {
        return jdbcTemplate.queryForList(
                "select id from league_team_player where team_id = ? and captain and ended_at is null",
                Long.class,
                teamId);
    }

    private int memberRows(Long communityId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from membership where community_id = ?", Integer.class, communityId);
    }

    private String nameOfMember(String memberId) {
        return jdbcTemplate.queryForObject(
                "select p.name from membership m join person p on p.id = m.person_id where m.id = ?",
                String.class,
                Long.valueOf(memberId));
    }

    private int peopleOnTeam(Long teamId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_team_player where team_id = ? and ended_at is null",
                Integer.class,
                teamId);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
