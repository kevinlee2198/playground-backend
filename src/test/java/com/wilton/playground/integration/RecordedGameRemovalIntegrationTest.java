package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RecordedGameRemovalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String BASKETBALL_STATS = "basketball_stats";
    private static final String TENNIS_STATS = "tennis_stats";

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        owner = account("rgr-owner");
    }

    @Test
    void loggerLeavesTheirTeam_statsGone_recordWritten_sideAndGuestsStay() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");
        assertThat(mutationTypename(
                        owner, "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL)))
                .isEqualTo("AddGameMediaLinkResponse");

        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(teams(gameId)).isEqualTo(teams);
        assertThat(roster(teams.get("A"))).isEmpty();
        assertThat(guestNames(teams.get("A"))).containsExactly("Cy");
        assertThat(rosters.pointsOfTeams(Long.valueOf(teams.get("A")))).containsExactly(21);
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
        assertThat(countFor("game_tag", gameId)).isZero();
        assertThat(countFor("game_media", gameId)).isOne();
    }

    @Test
    void singlesLogger_removesThemselves_sideAndScoreStay_statsGone() {
        String gameId = logTennisSingles(owner, me(), guest("Cy"), true);
        saveOwnStats(owner, StatsMutation.TENNIS, gameId, "aces: 3");
        Long sideId = singlesSideOf(gameId, owner);
        List<Map<String, Object>> setsBefore = setScores(sideId);
        assertThat(setsBefore).extracting(set -> set.get("games")).containsExactly(6, 6);

        assertThat(mutationTypename(owner, removeUserCall(sideId, owner))).isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(2);
        assertThat(rosters.singlesSideHasNoPlayer(sideId)).isTrue();
        assertThat(setScores(sideId)).isEqualTo(setsBefore);
        assertThat(statsCount(TENNIS_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_removesTheSideTheyLeft_withItsScore() {
        String gameId = logTennisSingles(owner, me(), guest("Cy"), true);
        Long sideId = singlesSideOf(gameId, owner);
        assertThat(mutationTypename(owner, removeUserCall(sideId, owner))).isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(mutationTypename(owner, RosterMutations.removeSide(sideId))).isEqualTo(RosterMutations.SIDE_REMOVED);

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(1);
        assertThat(setScores(sideId)).isEmpty();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void editorRemovesTheOwnerFromTheTeam_ownersStatsGone_noRecord() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");
        Account editor = editor(gameId);

        assertThat(mutationTypename(editor, removeUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void removeAthletes_ownerRemovesThemselvesAndTheEditor_bothStatsGone_onlyTheOwnerRecorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editorOn(gameId, teams.get("A"));
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");
        saveOwnStats(editor, StatsMutation.BASKETBALL, gameId, "assists: 4");

        assertThat(mutationTypename(owner, rosters.takeOff(teams.get("A"), owner.id(), editor.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, editor, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void ownerDeletesBothTeams_everyonesStatsGone_onlyTheOwnerRecorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editorOn(gameId, teams.get("B"));
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");
        saveOwnStats(editor, StatsMutation.BASKETBALL, gameId, "assists: 4");

        for (String teamId : teams.values()) {
            assertThat(mutationTypename(owner, RosterMutations.removeSide(teamId)))
                    .isEqualTo(RosterMutations.SIDE_REMOVED);
        }

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, editor, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_deletesTheirOwnTeam_recorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");

        assertThat(mutationTypename(owner, RosterMutations.removeSide(teams.get("A"))))
                .isEqualTo(RosterMutations.SIDE_REMOVED);

        assertThat(teams(gameId)).containsOnlyKeys("B");
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void ownerLeft_thenAddsThemselvesBack_recordCleared() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());

        assertThat(mutationTypename(owner, addUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);

        assertThat(roster(teams.get("A"))).containsExactly(owner.id());
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void ownerMovesThemselvesInTwoCalls_statsGone_recordClearedOnReturn() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");

        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
        assertThat(mutationTypename(owner, addUserCall(teams.get("B"), owner)))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);

        assertThat(roster(teams.get("B"))).containsExactly(owner.id());
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void plannedGame_selfLeave_statsKept_noRecord() {
        String gameId = plannedBasketball();
        String teamId = RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(gameId, "Team", owner.id()));
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        saveOwnStats(owner, StatsMutation.BASKETBALL, gameId, "assists: 2");

        assertThat(mutationTypename(owner, removeUserCall(teamId, owner))).isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertThat(roster(teamId)).isEmpty();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isOne();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void leaver_cannotSaveStatsAnymore() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);

        assertRefusedError(saveAssists(owner.tester(), owner.id(), gameId, 2));
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
    }

    private String scoredBasketball() {
        return logBasketball(owner, named("A", me(), guest("Cy")), named("B", guest("Di")), true);
    }

    private String plannedBasketball() {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            visibility: PUBLIC
                          }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private Account editor(String gameId) {
        Account editor = account("rgr-editor");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
        return editor;
    }

    private Account editorOn(String gameId, String teamId) {
        Account editor = editor(gameId);
        assertThat(mutationTypename(editor, addUserCall(teamId, editor))).isEqualTo(RosterMutations.ATHLETE_ADDED);
        return editor;
    }

    private Map<String, String> teams(String gameId) {
        List<Map<String, Object>> nodes = owner.tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.TEAM_NAMES))
                .execute()
                .path("game.sides")
                .entityList(MAP)
                .get();
        Map<String, String> idsByName = new HashMap<>();
        for (Map<String, Object> node : nodes) {
            idsByName.put((String) node.get("name"), (String) node.get("id"));
        }
        return idsByName;
    }

    private Long singlesSideOf(String gameId, Account player) {
        return rosters.sideOrNull(player.id(), Long.valueOf(gameId));
    }

    private List<Map<String, Object>> setScores(Long sideId) {
        return rosters.tennisSetsOfSinglesSide(sideId);
    }

    private List<Long> roster(String teamId) {
        return rosters.membersOfTeam(Long.valueOf(teamId));
    }

    private List<String> guestNames(String teamId) {
        return rosters.guestNamesOnTeam(Long.valueOf(teamId));
    }

    private List<Long> selfRemovals(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM game_self_removal WHERE game_id = ? ORDER BY user_id",
                Long.class,
                Long.parseLong(gameId));
    }

    private long statsCount(String table, Account player, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE user_id = ? AND game_id = ?",
                Long.class,
                player.id(),
                Long.parseLong(gameId));
    }

    private long countFor(String table, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private String removeUserCall(Object sideId, Account account) {
        return rosters.takeOff(sideId, account.id());
    }

    private String addUserCall(String teamId, Account account) {
        return rosters.addToTeam(teamId, account.id());
    }
}
