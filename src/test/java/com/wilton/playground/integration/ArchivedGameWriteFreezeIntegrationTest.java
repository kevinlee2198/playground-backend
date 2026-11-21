package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * An archived League's or Group's games can't be changed, through the real controllers, services and Cerbos. A caller
 * authorized for the write gets {@code GameReadOnlyError} whatever the game's state, and nothing is written;
 * everyone else gets the answer an active League gives them. Nobody opens a game or a series in an archived Group,
 * and leaving it stays open.
 */
class ArchivedGameWriteFreezeIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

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
    private int competitions;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("agw-admin");
        homeCaptain = provisionedTester("agw-home-captain");
        awayCaptain = provisionedTester("agw-away-captain");
        member = provisionedTester("agw-member");
        stranger = provisionedTester("agw-stranger");
        homeCaptainId = getCurrentUserId(homeCaptain);
        awayCaptainId = getCurrentUserId(awayCaptain);
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
    }

    // ============================================================================
    // A game's lifecycle
    // ============================================================================

    @Test
    void startGame_archived_admin_returnsGameReadOnlyError_gameStaysScheduled() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(answer(admin, startGame(competition.gameId()), "startGame"), competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
    }

    /** Ending is refused too, so a game in progress when its league is archived stays in progress. */
    @Test
    void endGame_archived_inProgressGame_returnsGameReadOnlyError_gameStaysInProgress() {
        Competition competition = competition("UNLISTED");
        inProgress(competition);
        archive(competition.leagueId());

        assertReadOnly(answer(admin, endGame(competition.gameId()), "endGame"), competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("IN_PROGRESS");
    }

    @Test
    void finalizeGameResults_archived_completeGame_returnsGameReadOnlyError() {
        Competition competition = competition("UNLISTED");
        complete(competition);
        archive(competition.leagueId());

        assertReadOnly(
                answer(admin, finalizeGameResults(competition.gameId()), "finalizeGameResults"), competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("COMPLETE");
    }

    /** Reopening a confirmed game would clear its confirmation: a void in effect. */
    @Test
    void unfinalizeGameResults_archived_confirmedGame_returnsGameReadOnlyError_confirmationKept() {
        Competition competition = competition("UNLISTED");
        confirmed(competition);
        Map<String, Object> confirmedRow = resultRow(competition.gameId());
        archive(competition.leagueId());

        assertReadOnly(
                answer(admin, unfinalizeGameResults(competition.gameId()), "unfinalizeGameResults"),
                competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
        assertThat(resultRow(competition.gameId())).isEqualTo(confirmedRow);
        assertThat(confirmedRow.get("confirmed_at")).isNotNull();
    }

    @Test
    void cancelGame_archived_pastScheduledGame_returnsGameReadOnlyError_gameStaysScheduled() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(answer(admin, cancelGame(competition.gameId()), "cancelGame"), competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
    }

    /** Guard: a member has no game:start, so learns nothing of the archive. */
    @Test
    void startGame_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        List<String> archivedAnswer = topLevelErrors(member, startGame(archived.gameId()), "startGame");
        List<String> activeAnswer = topLevelErrors(member, startGame(active.gameId()), "startGame");

        assertThat(activeAnswer).containsExactly("FORBIDDEN");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
        assertThat(gameStatus(archived.gameId())).isEqualTo("SCHEDULED");
    }

    /** Guard: a stranger who cannot read a PRIVATE game is told it is not found, archived or not. */
    @Test
    void cancelGame_stranger_privateGame_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        makePrivate(archived);
        makePrivate(active);
        archive(archived.leagueId());

        Map<String, Object> archivedAnswer = answer(stranger, cancelGame(archived.gameId()), "cancelGame");
        Map<String, Object> activeAnswer = answer(stranger, cancelGame(active.gameId()), "cancelGame");

        assertThat(activeAnswer).containsEntry("__typename", "GameNotFoundError");
        assertThat(withoutIds(archivedAnswer)).isEqualTo(withoutIds(activeAnswer));
        assertThat(gameStatus(archived.gameId())).isEqualTo("SCHEDULED");
    }

    /** Guard: on an active league the admin's start goes through. */
    @Test
    void startGame_activeLeague_admin_stillStarts() {
        Competition competition = competition("UNLISTED");

        assertThat(answer(admin, startGame(competition.gameId()), "startGame"))
                .containsEntry("__typename", "StartGameResponse");
        assertThat(gameStatus(competition.gameId())).isEqualTo("IN_PROGRESS");
    }

    // ============================================================================
    // Editing and deleting a game
    // ============================================================================

    @Test
    void updateGame_archived_admin_newStartDate_returnsGameReadOnlyError_startUnchanged() {
        Competition competition = competition("UNLISTED");
        Instant start = startDate(competition.gameId());
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        updateGame(
                                competition.gameId(), "startDate: \"%s\"".formatted(start.minus(1, ChronoUnit.HOURS))),
                        "updateGame"),
                competition.gameId());
        assertThat(startDate(competition.gameId())).isEqualTo(start);
    }

    /** An archive leaves a past game SCHEDULED; moving it into the future would make it an upcoming game again. */
    @Test
    void updateGame_archived_pastGameIntoTheFuture_isRefused_soNoUpcomingGameReappears() {
        Competition competition = competition("UNLISTED");
        Instant start = startDate(competition.gameId());
        archive(competition.leagueId());
        Instant nextWeek = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        assertReadOnly(
                answer(admin, updateGame(competition.gameId(), "startDate: \"%s\"".formatted(nextWeek)), "updateGame"),
                competition.gameId());
        assertThat(startDate(competition.gameId())).isEqualTo(start).isBefore(Instant.now());
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
    }

    /** The whole edit is refused, not only its time and place. */
    @Test
    void updateGame_archived_descriptionOnly_returnsGameReadOnlyError() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(admin, updateGame(competition.gameId(), "description: \"Moved indoors\""), "updateGame"),
                competition.gameId());
        assertThat(description(competition.gameId())).isNull();
    }

    /** The admin who scheduled the game owns it, and only the owner may delete a game. */
    @Test
    void deleteGame_archived_owner_returnsGameReadOnlyError_gameStays() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(answer(admin, deleteGame(competition.gameId()), "deleteGame"), competition.gameId());
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
    }

    /** Guard: on an active league the admin's edit goes through. */
    @Test
    void updateGame_activeLeague_admin_stillUpdates() {
        Competition competition = competition("UNLISTED");

        assertThat(answer(admin, updateGame(competition.gameId(), "description: \"Moved indoors\""), "updateGame"))
                .containsEntry("__typename", "UpdateGameResponse");
        assertThat(description(competition.gameId())).isEqualTo("Moved indoors");
    }

    /** Guard: a member can read the game but has no game:update, so learns nothing of the archive. */
    @Test
    void updateGame_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        List<String> archivedAnswer =
                topLevelErrors(member, updateGame(archived.gameId(), "description: \"Moved indoors\""), "updateGame");
        List<String> activeAnswer =
                topLevelErrors(member, updateGame(active.gameId(), "description: \"Moved indoors\""), "updateGame");

        assertThat(activeAnswer).containsExactly("FORBIDDEN");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
        assertThat(description(archived.gameId())).isNull();
    }

    // ============================================================================
    // Scores and team details
    // ============================================================================

    @Test
    void updateGameParticipant_archived_admin_scoreEdit_returnsGameReadOnlyError_scoreUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        updateTeamInstance(competition.homeTeamInstanceId(), basketballScore(5)),
                        "updateGameParticipant"),
                competition.gameId());
        assertThat(score(competition.homeTeamInstanceId())).isZero();
    }

    /** On an active league the owner's edit after the confirmation moves the standings; on an archived one, nothing. */
    @Test
    void scoreEdit_archived_confirmedGame_isRefused_standingsDoNotMove() {
        Competition competition = competition("UNLISTED");
        confirmed(competition);
        archive(competition.leagueId());
        List<String> standingsBefore = standings(competition);
        assertThat(standingsBefore).containsExactly("Home:1:1:0", "Away:2:0:1");

        assertReadOnly(
                answer(
                        admin,
                        updateTeamInstance(competition.homeTeamInstanceId(), basketballScore(0)),
                        "updateGameParticipant"),
                competition.gameId());
        assertThat(standings(competition)).isEqualTo(standingsBefore);
        assertThat(score(competition.homeTeamInstanceId())).isEqualTo(90);
    }

    @Test
    void updateGameParticipants_archived_admin_returnsGameReadOnlyError_noScoreChanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        """
                        updateGameParticipants(input: { teamInstances: { teamInstances: [
                          { id: "%d", %s }, { id: "%d", %s }
                        ] } })""".formatted(
                                        competition.homeTeamInstanceId(),
                                        basketballScore(5),
                                        competition.awayTeamInstanceId(),
                                        basketballScore(3)),
                        "updateGameParticipants"),
                competition.gameId());
        assertThat(score(competition.homeTeamInstanceId())).isZero();
        assertThat(score(competition.awayTeamInstanceId())).isZero();
    }

    @Test
    void renameTeamInstance_archived_admin_returnsGameReadOnlyError_nameUnchanged() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        updateTeamInstance(competition.homeTeamInstanceId(), "name: \"Renamed\""),
                        "updateGameParticipant"),
                competition.gameId());
        assertThat(teamInstanceName(competition.homeTeamInstanceId())).isEqualTo("Home");
    }

    /** Guard: on an active league the admin's score edit goes through. */
    @Test
    void scoreEdit_activeLeague_admin_stillEdits() {
        Competition competition = competition("UNLISTED");

        assertThat(answer(
                        admin,
                        updateTeamInstance(competition.homeTeamInstanceId(), basketballScore(5)),
                        "updateGameParticipant"))
                .containsEntry("__typename", "UpdateGameParticipantResponse");
        assertThat(score(competition.homeTeamInstanceId())).isEqualTo(5);
    }

    /** Guard: a member has no team-instance:update, so learns nothing of the archive. */
    @Test
    void updateGameParticipant_member_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        archive(archived.leagueId());

        List<String> archivedAnswer = topLevelErrors(
                member, updateTeamInstance(archived.homeTeamInstanceId(), basketballScore(5)), "updateGameParticipant");
        List<String> activeAnswer = topLevelErrors(
                member, updateTeamInstance(active.homeTeamInstanceId(), basketballScore(5)), "updateGameParticipant");

        assertThat(activeAnswer).containsExactly("FORBIDDEN");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
        assertThat(score(archived.homeTeamInstanceId())).isZero();
    }

    // ============================================================================
    // Rosters
    // ============================================================================

    /**
     * Anyone may join a PUBLIC game's team, so a stranger to the UNLISTED league learns that the game is read-only;
     * the league itself stays hidden from them.
     */
    @Test
    void joinTeam_archived_stranger_publicGame_returnsGameReadOnlyError_rosterUnchanged_andTheLeagueStaysHidden() {
        Competition competition = competition("UNLISTED");
        Long strangerId = getCurrentUserId(stranger);
        List<Long> rosterBefore = roster(competition.homeTeamInstanceId());
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        stranger,
                        addUserToTeamInstance(competition.homeTeamInstanceId(), strangerId),
                        "addUserToTeamInstance"),
                competition.gameId());
        assertThat(roster(competition.homeTeamInstanceId()))
                .isEqualTo(rosterBefore)
                .doesNotContain(strangerId);
        assertThat(gameSeenBy(stranger, competition.gameId()))
                .containsEntry("id", competition.gameId().toString())
                .containsEntry("league", null);
    }

    /** History is not rewritten: a player cannot take themself off a past game of an archived league. */
    @Test
    void leaveTeam_archived_rosteredCaptain_returnsGameReadOnlyError_stillRostered() {
        Competition competition = competition("UNLISTED");
        assertThat(roster(competition.homeTeamInstanceId())).contains(homeCaptainId);
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        homeCaptain,
                        removeUserFromTeamInstance(competition.homeTeamInstanceId(), homeCaptainId),
                        "removeUserFromTeamInstance"),
                competition.gameId());
        assertThat(roster(competition.homeTeamInstanceId())).contains(homeCaptainId);
    }

    @Test
    void addGameParticipant_team_archived_admin_returnsGameReadOnlyError_noTeamInstanceRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        "addGameParticipant(input: { teamInstance: { gameId: \"%d\", name: \"Third\" } })"
                                .formatted(competition.gameId()),
                        "addGameParticipant"),
                competition.gameId());
        assertThat(teamInstanceNames(competition.gameId())).containsExactlyInAnyOrder("Home", "Away");
    }

    @Test
    void removeGameParticipant_team_archived_admin_returnsGameReadOnlyError_teamInstanceStays() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        "removeGameParticipant(input: { teamInstance: { id: \"%d\" } })"
                                .formatted(competition.awayTeamInstanceId()),
                        "removeGameParticipant"),
                competition.gameId());
        assertThat(teamInstanceNames(competition.gameId())).containsExactlyInAnyOrder("Home", "Away");
    }

    /** Guard: nobody but an invitee or a manager may join a PRIVATE game, so the stranger learns nothing of the archive. */
    @Test
    void joinTeam_privateGame_stranger_sameAnswerForArchivedAndActiveLeague() {
        Competition archived = competition("UNLISTED");
        Competition active = competition("UNLISTED");
        makePrivate(archived);
        makePrivate(active);
        Long strangerId = getCurrentUserId(stranger);
        archive(archived.leagueId());

        List<String> archivedAnswer = topLevelErrors(
                stranger, addUserToTeamInstance(archived.homeTeamInstanceId(), strangerId), "addUserToTeamInstance");
        List<String> activeAnswer = topLevelErrors(
                stranger, addUserToTeamInstance(active.homeTeamInstanceId(), strangerId), "addUserToTeamInstance");

        assertThat(activeAnswer).containsExactly("FORBIDDEN");
        assertThat(archivedAnswer).isEqualTo(activeAnswer);
        assertThat(roster(archived.homeTeamInstanceId())).doesNotContain(strangerId);
    }

    /**
     * Guard: the schedule holds its league's share lock when it creates the game's two team instances, and their gate
     * takes the same lock again without waiting; each team's roster is snapshotted onto its team instance.
     */
    @Test
    void createScheduledGame_activeLeague_stillCreatesBothTeamInstances() {
        Competition competition = competition("UNLISTED");

        assertThat(teamInstanceNames(competition.gameId())).containsExactlyInAnyOrder("Home", "Away");
        assertThat(roster(competition.homeTeamInstanceId())).containsExactly(homeCaptainId);
        assertThat(roster(competition.awayTeamInstanceId())).containsExactly(awayCaptainId);
    }

    // ============================================================================
    // Stats
    // ============================================================================

    @Test
    void saveBasketballStats_archived_admin_returnsGameReadOnlyError_noStatsRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(admin, saveBasketballStats(competition.gameId(), homeCaptainId), "saveBasketballStats"),
                competition.gameId());
        assertThat(statsRows(competition.gameId())).isZero();
    }

    @Test
    void saveBasketballStatsBulk_archived_admin_returnsGameReadOnlyError_noStatsRow() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        """
                        saveBasketballStatsBulk(input: { gameId: "%d", stats: [
                          { userId: "%d", assists: 5 }, { userId: "%d", assists: 3 }
                        ] })""".formatted(competition.gameId(), homeCaptainId, awayCaptainId),
                        "saveBasketballStatsBulk"),
                competition.gameId());
        assertThat(statsRows(competition.gameId())).isZero();
    }

    /** Guard: on an active league the admin's stat save goes through. */
    @Test
    void saveBasketballStats_activeLeague_admin_stillSaves() {
        Competition competition = competition("UNLISTED");

        assertThat(typename(admin, saveBasketballStats(competition.gameId(), homeCaptainId), "saveBasketballStats"))
                .isEqualTo("SaveBasketballStatsResponse");
        assertThat(statsRows(competition.gameId())).isEqualTo(1);
    }

    // ============================================================================
    // Invitations, editors and media
    // ============================================================================

    @Test
    void sendGameInvitations_archived_owner_returnsGameReadOnlyError_noInvitationRow() {
        Competition competition = competition("UNLISTED");
        Long strangerId = getCurrentUserId(stranger);
        archive(competition.leagueId());

        assertReadOnly(
                answer(
                        admin,
                        "sendGameInvitations(input: { gameId: \"%d\", userIds: [\"%d\"] })"
                                .formatted(competition.gameId(), strangerId),
                        "sendGameInvitations"),
                competition.gameId());
        assertThat(invitationStatuses(competition.gameId())).isEmpty();
    }

    /** Guard: answering an invitation already held stays open; this one was sent before the archive. */
    @Test
    void acceptGameInvitation_archived_invitee_stillAccepts() {
        Competition competition = competition("UNLISTED");
        Long invitationId = invite(competition, getCurrentUserId(stranger));
        archive(competition.leagueId());

        assertThat(typename(
                        stranger,
                        "acceptGameInvitation(input: { invitationId: \"%d\" })".formatted(invitationId),
                        "acceptGameInvitation"))
                .isEqualTo("AcceptGameInvitationResponse");
        assertThat(invitationStatuses(competition.gameId())).containsExactly("ACCEPTED");
    }

    /** Guard: an organizer may still withdraw an invitation sent before the archive. */
    @Test
    void cancelGameInvitation_archived_owner_stillCancels() {
        Competition competition = competition("UNLISTED");
        Long invitationId = invite(competition, getCurrentUserId(stranger));
        archive(competition.leagueId());

        assertThat(typename(
                        admin,
                        "cancelGameInvitation(input: { invitationId: \"%d\" })".formatted(invitationId),
                        "cancelGameInvitation"))
                .isEqualTo("CancelGameInvitationResponse");
        assertThat(invitationStatuses(competition.gameId())).containsExactly("CANCELLED");
    }

    /** Guard: managing a game's editors stays open, so an editor can still add or remove its media. */
    @Test
    void addGameEditor_archived_owner_stillAdds() {
        Competition competition = competition("UNLISTED");
        archive(competition.leagueId());

        assertThat(typename(
                        admin,
                        "addGameEditor(input: { gameId: \"%d\", userId: \"%d\" })"
                                .formatted(competition.gameId(), memberId),
                        "addGameEditor"))
                .isEqualTo("AddGameEditorResponse");
        assertThat(gameRole(competition.gameId(), memberId)).isEqualTo("EDITOR");
    }

    /** Guard: media stays open; the game was started before the archive, so a rostered player may stream it. */
    @Test
    void startLivestream_archived_inProgressGame_participant_stillStarts() {
        Competition competition = competition("UNLISTED");
        inProgress(competition);
        archive(competition.leagueId());

        assertThat(typename(homeCaptain, """
                        startLivestream(input: {
                          gameId: "%d", source: YOUTUBE, title: "Final",
                          url: "https://www.youtube.com/live/final", embedUrl: "https://www.youtube.com/embed/final"
                        })""".formatted(competition.gameId()), "startLivestream"))
                .isEqualTo("StartLivestreamResponse");
        assertThat(mediaTypes(competition.gameId())).containsExactly("LIVESTREAM");
    }

    // ============================================================================
    // An archived Group: its games are read-only, and nobody opens a game or a series in it
    // ============================================================================

    @Test
    void startGame_groupGame_archivedGroup_returnsGameReadOnlyError() {
        GroupGame groupGame = groupGame();
        archiveGroup(groupGame.groupId());

        assertReadOnly(answer(member, startGame(groupGame.gameId()), "startGame"), groupGame.gameId());
        assertThat(gameStatus(groupGame.gameId())).isEqualTo("SCHEDULED");
    }

    /** {@code member} owns the game, so may add themself to its team while the Group is active. */
    @Test
    void joinTeam_groupGame_archivedGroup_returnsGameReadOnlyError() {
        GroupGame groupGame = groupGame();
        Long teamInstanceId = addTeam(member, groupGame.gameId(), "Home");
        archiveGroup(groupGame.groupId());

        assertReadOnly(
                answer(member, addUserToTeamInstance(teamInstanceId, memberId), "addUserToTeamInstance"),
                groupGame.gameId());
        assertThat(roster(teamInstanceId)).isEmpty();
    }

    @Test
    void createGameFromSeriesOccurrence_archivedGroup_returnsGroupArchivedError_noGame() {
        GroupSeries series = groupSeries();
        archiveGroup(series.groupId());

        assertThat(typename(
                        member,
                        "createGameFromSeriesOccurrence(input: { seriesId: \"%d\", occurrenceDate: \"%s\" })"
                                .formatted(series.seriesId(), series.occurrenceDate()),
                        "createGameFromSeriesOccurrence"))
                .isEqualTo("GroupArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game where source_series_id = ?", Integer.class, series.seriesId()))
                .isZero();
    }

    /** Guard of the answer: the race rows pin that it is decided under the group's share lock. */
    @Test
    void createGameSeries_archivedGroup_returnsGroupArchivedError_noSeriesRow() {
        Long groupId = Long.parseLong(new GroupTestFixtures(admin).createGroup("Pickup"));
        archiveGroup(groupId);

        assertThat(typename(
                        admin,
                        """
                        createGameSeries(input: {
                          groupId: %d, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, sportType: BASKETBALL,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        })""".formatted(
                                groupId, Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)),
                        "createGameSeries"))
                .isEqualTo("GroupArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game_series where group_id = ?", Integer.class, groupId))
                .isZero();
    }

    /** Guard: leaving stays open on an archived Group; the departure locks the Group without refusing. */
    @Test
    void leaveGroup_archivedGroup_stillSucceeds() {
        GroupGame groupGame = groupGame();
        archiveGroup(groupGame.groupId());

        assertThat(typename(member, "leaveGroup(groupId: \"%d\")".formatted(groupGame.groupId()), "leaveGroup"))
                .isEqualTo("LeaveGroupResponse");
        assertThat(departed(groupGame.groupId(), memberId)).isTrue();
    }

    /** Guard: an admin may still remove a member of an archived Group. */
    @Test
    void removeGroupMember_archivedGroup_stillSucceeds() {
        GroupGame groupGame = groupGame();
        archiveGroup(groupGame.groupId());

        assertThat(typename(
                        admin,
                        "removeGroupMember(input: { groupId: \"%d\", userId: \"%d\" })"
                                .formatted(groupGame.groupId(), memberId),
                        "removeGroupMember"))
                .isEqualTo("RemoveGroupMemberResponse");
        assertThat(departed(groupGame.groupId(), memberId)).isTrue();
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
        String name = "Game Freeze " + ++competitions;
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

    /** The competition's game, started by the admin (IN_PROGRESS). */
    private void inProgress(Competition competition) {
        assertThat(typename(admin, startGame(competition.gameId()), "startGame"))
                .isEqualTo("StartGameResponse");
    }

    /** The competition's game, started and then ended by the admin (COMPLETE). */
    private void complete(Competition competition) {
        inProgress(competition);
        assertThat(typename(admin, endGame(competition.gameId()), "endGame")).isEqualTo("EndGameResponse");
    }

    /** Home 90, Away 80, reported by the home captain and confirmed by the away captain (FINALIZED). */
    private void confirmed(Competition competition) {
        leagues.reportWithScore(
                homeCaptain,
                competition.gameId().toString(),
                competition.homeTeamInstanceId().toString(),
                90,
                competition.awayTeamInstanceId().toString(),
                80);
        assertThat(typename(
                        awayCaptain,
                        "confirmGameResult(input: { gameId: \"%d\" })".formatted(competition.gameId()),
                        "confirmGameResult"))
                .isEqualTo("ConfirmGameResultResponse");
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
    }

    /** The competition's game made PRIVATE by the admin, while the league is active. */
    private void makePrivate(Competition competition) {
        assertThat(typename(
                        admin,
                        "updateGame(input: { id: \"%d\", visibility: PRIVATE })".formatted(competition.gameId()),
                        "updateGame"))
                .isEqualTo("UpdateGameResponse");
    }

    private void archive(Long leagueId) {
        assertThat(typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(leagueId), "archiveLeague"))
                .isEqualTo("ArchiveLeagueResponse");
    }

    /** The admin, the game's owner, invites {@code inviteeId} to the competition's game; returns the invitation id. */
    private Long invite(Competition competition, Long inviteeId) {
        return Long.parseLong(admin.document("""
                        mutation { sendGameInvitation(input: { gameId: "%d", userId: "%d" }) {
                          ... on SendGameInvitationResponse { invitation { id } }
                        } }
                        """.formatted(competition.gameId(), inviteeId))
                .execute()
                .path("sendGameInvitation.invitation.id")
                .entity(String.class)
                .get());
    }

    /** The ids of {@link #groupGame()}: a group, its series, the first occurrence's date and the game made from it. */
    private record GroupGame(Long groupId, Long seriesId, LocalDate occurrenceDate, Long gameId) {}

    /** The ids of {@link #groupSeries()}: a group, its series and the date of its first occurrence. */
    private record GroupSeries(Long groupId, Long seriesId, LocalDate occurrenceDate) {}

    /**
     * A group created by {@code admin} with one weekly BASKETBALL series starting tomorrow and {@code member} added;
     * no occurrence is materialized.
     */
    private GroupSeries groupSeries() {
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Pickup");
        String seriesId = groups.createGameSeries(groupId);
        groups.addGroupMember(groupId, memberId);
        LocalDate occurrenceDate = jdbcTemplate
                .queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, Long.parseLong(seriesId))
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        return new GroupSeries(Long.parseLong(groupId), Long.parseLong(seriesId), occurrenceDate);
    }

    /**
     * A {@link #groupSeries()} whose first occurrence {@code member} answers YES for and then materializes, so
     * {@code member} owns the game. The game is then moved a day into the past, so an archive of the group leaves it
     * SCHEDULED.
     */
    private GroupGame groupGame() {
        GroupSeries series = groupSeries();
        member.document("""
                        mutation { upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s", answer: YES }) {
                          ... on UpsertOccurrenceRsvpResponse { rsvp { status } }
                        } }
                        """.formatted(series.seriesId(), series.occurrenceDate()))
                .execute()
                .path("upsertOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo("YES");
        String gameId = member.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(series.seriesId(), series.occurrenceDate()))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        jdbcTemplate.update(
                "update game set start_date = ? where id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)),
                Long.parseLong(gameId));
        assertThat(gameStatus(Long.parseLong(gameId))).isEqualTo("SCHEDULED");
        return new GroupGame(series.groupId(), series.seriesId(), series.occurrenceDate(), Long.parseLong(gameId));
    }

    /** A team named {@code name} added to the game by {@code caller}; returns its team instance id. */
    private static Long addTeam(HttpGraphQlTester caller, Long gameId, String name) {
        return Long.parseLong(caller.document("""
                        mutation { addGameParticipant(input: { teamInstance: { gameId: "%d", name: "%s" } }) {
                          ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                        } }
                        """.formatted(gameId, name))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get());
    }

    private boolean departed(Long groupId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select departed_at is not null from group_membership where group_id = ? and user_id = ?",
                Boolean.class,
                groupId,
                userId);
    }

    private void archiveGroup(Long groupId) {
        assertThat(typename(admin, "archiveGroup(groupId: \"%d\")".formatted(groupId), "archiveGroup"))
                .isEqualTo("ArchiveGroupResponse");
    }

    private static String startGame(Long gameId) {
        return "startGame(input: { id: \"%d\" })".formatted(gameId);
    }

    private static String endGame(Long gameId) {
        return "endGame(input: { id: \"%d\" })".formatted(gameId);
    }

    private static String finalizeGameResults(Long gameId) {
        return "finalizeGameResults(input: { id: \"%d\" })".formatted(gameId);
    }

    private static String unfinalizeGameResults(Long gameId) {
        return "unfinalizeGameResults(input: { id: \"%d\" })".formatted(gameId);
    }

    private static String cancelGame(Long gameId) {
        return "cancelGame(input: { gameId: \"%d\" })".formatted(gameId);
    }

    /** {@code fields} is the input's fields after the id, in GraphQL syntax. */
    private static String updateGame(Long gameId, String fields) {
        return "updateGame(input: { id: \"%d\", %s })".formatted(gameId, fields);
    }

    private static String deleteGame(Long gameId) {
        return "deleteGame(input: { id: \"%d\" })".formatted(gameId);
    }

    /** {@code fields} is the team instance input's fields after the id, in GraphQL syntax. */
    private static String updateTeamInstance(Long teamInstanceId, String fields) {
        return "updateGameParticipant(input: { teamInstance: { id: \"%d\", %s } })".formatted(teamInstanceId, fields);
    }

    private static String basketballScore(int score) {
        return "metadata: { basketball: { score: %d } }".formatted(score);
    }

    private static String addUserToTeamInstance(Long teamInstanceId, Long userId) {
        return "addUserToTeamInstance(input: { teamInstanceId: \"%d\", userId: \"%d\" })"
                .formatted(teamInstanceId, userId);
    }

    private static String removeUserFromTeamInstance(Long teamInstanceId, Long userId) {
        return "removeUserFromTeamInstance(input: { teamInstanceId: \"%d\", userId: \"%d\" })"
                .formatted(teamInstanceId, userId);
    }

    /** Five assists for {@code userId} on the game. */
    private static String saveBasketballStats(Long gameId, Long userId) {
        return "saveBasketballStats(input: { gameId: \"%d\", userId: \"%d\", assists: 5 })".formatted(gameId, userId);
    }

    /** The game as {@code caller} reads it: its {@code id} and its {@code league}, null when hidden from them. */
    private static Map<String, Object> gameSeenBy(HttpGraphQlTester caller, Long gameId) {
        return caller.document("query { game(id: \"%d\") { id league { id } } }".formatted(gameId))
                .execute()
                .path("game")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    /** The competition's season standings as {@code name:rank:wins:losses}, in rank order. */
    private List<String> standings(Competition competition) {
        return admin
                .document("""
                        query { league(idOrSlug: "%d") { season(id: "%d") { standings {
                          rank team { name } wins losses
                        } } } }
                        """.formatted(competition.leagueId(), competition.seasonId()))
                .execute()
                .path("league.season.standings")
                .entityList(Map.class)
                .get()
                .stream()
                .map(row -> "%s:%s:%s:%s"
                        .formatted(
                                ((Map<?, ?>) row.get("team")).get("name"),
                                row.get("rank"),
                                row.get("wins"),
                                row.get("losses")))
                .toList();
    }

    /**
     * Runs {@code call} as a mutation and returns its answer: the {@code __typename}, the {@code message} when it is
     * an error, and the {@code gameId} when it is a {@code GameReadOnlyError}. For a union that has that member.
     */
    private Map<String, Object> answer(HttpGraphQlTester caller, String call, String field) {
        return caller.document("mutation { " + call
                        + " { __typename ... on Error { message } ... on GameReadOnlyError { gameId } } }")
                .execute()
                .path(field)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    /** Runs {@code call} as a mutation and returns only its {@code __typename}: valid for every union. */
    private static String typename(HttpGraphQlTester caller, String call, String field) {
        return caller.document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    /** Runs {@code call} as a mutation that answers with top-level errors only; returns their classifications. */
    private static List<String> topLevelErrors(HttpGraphQlTester caller, String call, String field) {
        List<String> classifications = new ArrayList<>();
        caller.document("mutation { " + call + " { __typename } }")
                .execute()
                .errors()
                .satisfy(errors -> errors.forEach(error ->
                        classifications.add(String.valueOf(error.getExtensions().get("classification")))))
                .path(field)
                .pathDoesNotExist();
        return classifications;
    }

    /** The answer with every id in its message masked, to compare answers about two different competitions. */
    private static Map<String, Object> withoutIds(Map<String, Object> answer) {
        Map<String, Object> masked = new HashMap<>(answer);
        masked.computeIfPresent("message", (key, message) -> ((String) message).replaceAll("\\d+", "#"));
        return masked;
    }

    private static void assertReadOnly(Map<String, Object> answer, Long gameId) {
        assertThat(answer)
                .containsEntry("__typename", "GameReadOnlyError")
                .containsEntry("gameId", gameId.toString())
                .containsEntry("message", "Game " + gameId + " is read-only: its league or group is archived");
    }

    private String gameStatus(Long gameId) {
        return jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, gameId);
    }

    private Instant startDate(Long gameId) {
        return jdbcTemplate
                .queryForObject("select start_date from game where id = ?", Timestamp.class, gameId)
                .toInstant();
    }

    private String description(Long gameId) {
        return jdbcTemplate.queryForObject("select description from game where id = ?", String.class, gameId);
    }

    private int score(Long teamInstanceId) {
        return jdbcTemplate.queryForObject(
                "select score from basketball_team_metadata where team_instance_id = ?", Integer.class, teamInstanceId);
    }

    private String teamInstanceName(Long teamInstanceId) {
        return jdbcTemplate.queryForObject("select name from team_instance where id = ?", String.class, teamInstanceId);
    }

    private List<String> teamInstanceNames(Long gameId) {
        return jdbcTemplate.queryForList("select name from team_instance where game_id = ?", String.class, gameId);
    }

    /** The team instance's roster, as user ids in ascending order. */
    private List<Long> roster(Long teamInstanceId) {
        return jdbcTemplate.queryForList(
                "select user_id from team_instance_members where team_instance_id = ? order by user_id",
                Long.class,
                teamInstanceId);
    }

    private int statsRows(Long gameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from basketball_stats where game_id = ?", Integer.class, gameId);
    }

    private List<String> invitationStatuses(Long gameId) {
        return jdbcTemplate.queryForList("select status from game_invitation where game_id = ?", String.class, gameId);
    }

    private String gameRole(Long gameId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select role from game_member where game_id = ? and user_id = ?", String.class, gameId, userId);
    }

    private List<String> mediaTypes(Long gameId) {
        return jdbcTemplate.queryForList("select media_type from game_media where game_id = ?", String.class, gameId);
    }

    private Map<String, Object> resultRow(Long gameId) {
        return jdbcTemplate.queryForMap(
                "select reported_by_id, reported_at, confirmed_by_id, confirmed_at from game_result where id = ?",
                gameId);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
