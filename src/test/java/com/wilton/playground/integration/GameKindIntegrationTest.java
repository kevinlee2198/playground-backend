package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GameKindIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final List<String> NOTHING_PLAYED = List.of("Blues:0:0", "Reds:0:0");
    private static final List<String> REDS_WON = List.of("Blues:0:1", "Reds:1:0");

    private Account admin;
    private Account captain;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;

    @BeforeEach
    void aLeagueWithTwoTeams() {
        admin = account("kind-admin");
        captain = account("kind-captain");
        fixtures = new LeagueTestFixtures(admin.tester());
        leagueId = fixtures.createLeague(fixtures.createOrganization("Kind Org"), "Kind League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, captain.tester(), captain.id());
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, captain.id()), captain.id());
    }

    @Test
    void aSeasonsGameWithoutAKind_isRegular_andOneScheduledAsAPlayoffIsOne() {
        assertThat(kind(schedule(""))).isEqualTo("REGULAR");
        assertThat(kind(schedule("kind: null"))).isEqualTo("REGULAR");
        assertThat(kind(schedule("kind: PLAYOFF"))).isEqualTo("PLAYOFF");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLAYOFF", "FRIENDLY"})
    void aConfirmedGameThatIsNotRegular_hasAResultButIsNotInTheTable(String kind) {
        String gameId = schedule("kind: " + kind);

        redsWin(gameId);

        assertThat(standings()).containsExactlyElementsOf(NOTHING_PLAYED);
        assertThat(this.<Map<String, Object>>game(gameId, "result { state }")).containsEntry("state", "FINAL");
    }

    @Test
    void aForfeitedPlayoff_isNotInTheTable() {
        String gameId = schedule("kind: PLAYOFF");

        assertThat(mutationTypename(
                        admin,
                        "forfeitGame(input: { gameId: %s, winnerSideId: %s })".formatted(gameId, side(gameId, "Reds"))))
                .isEqualTo("ForfeitGameResponse");

        assertThat(standings()).containsExactlyElementsOf(NOTHING_PLAYED);
    }

    @Test
    void aGameMadeAFriendlyAfterItsResult_leavesTheTable_andComesBackAsARegularOne() {
        String gameId = schedule("");
        redsWin(gameId);
        assertThat(standings()).containsExactlyElementsOf(REDS_WON);

        assertThat(changeKind(gameId, "FRIENDLY")).isEqualTo("UpdateGameResponse");
        assertThat(standings()).containsExactlyElementsOf(NOTHING_PLAYED);

        assertThat(changeKind(gameId, "REGULAR")).isEqualTo("UpdateGameResponse");
        assertThat(standings()).containsExactlyElementsOf(REDS_WON);
    }

    @Test
    void aChangedKind_isALiveChangeOfTheGame_andTheSameKindIsNot() {
        String gameId = schedule("");
        int before = game(gameId, "revision");

        changeKind(gameId, "REGULAR");
        assertThat(this.<Integer>game(gameId, "revision")).isEqualTo(before);

        changeKind(gameId, "PLAYOFF");
        assertThat(this.<Integer>game(gameId, "revision")).isEqualTo(before + 1);
    }

    @Test
    void aKindChangedOnceTheGameHasBegun_isAChangeOfTheGame_andNoneIsBefore() {
        String gameId = schedule("");
        changeKind(gameId, "PLAYOFF");
        assertThat(whoChangedTheKind(gameId)).isEmpty();

        rosters.letTheStartPass(gameId);
        changeKind(gameId, "FRIENDLY");
        changeKind(gameId, "FRIENDLY");
        assertThat(whoChangedTheKind(gameId)).containsExactly(admin.id());
    }

    @Test
    void aGameInNoSeason_hasNoKindAndTakesNone_andASeasonsGameKeepsOne() {
        String plannedId = startedGame(admin, "basketball", "format: FIVE_ON_FIVE");
        String leagueGameId = schedule("");

        assertThat(kind(plannedId)).isNull();
        assertThat(changeKind(plannedId, "FRIENDLY")).isEqualTo("InputError");
        assertThat(kind(plannedId)).isNull();
        assertThat(changeKind(leagueGameId, "null")).isEqualTo("InputError");
        assertThat(kind(leagueGameId)).isEqualTo("REGULAR");
    }

    @Test
    void aPlayerOfTheLeague_doesNotChangeTheKind() {
        String gameId = schedule("");

        assertThat(changeKind(captain, gameId, "FRIENDLY")).isEqualTo("RefusedError");
        assertThat(kind(gameId)).isEqualTo("REGULAR");
    }

    private void redsWin(String gameId) {
        rosters.letTheStartPass(gameId);
        fixtures.reportWithScore(captain.tester(), gameId, side(gameId, "Reds"), 3, side(gameId, "Blues"), 1);
        assertThat(mutationTypename(
                        admin, LeagueTestFixtures.confirm(gameId, side(gameId, "Reds"), 3, side(gameId, "Blues"), 1)))
                .isEqualTo("ConfirmGameResultResponse");
    }

    private List<Long> whoChangedTheKind(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT by_user_id FROM game_change WHERE game_id = ? AND action = 'KIND_CHANGED'",
                Long.class,
                Long.valueOf(gameId));
    }

    private String side(String gameId, String team) {
        return fixtures.sideId(gameId, team);
    }

    private String schedule(String kind) {
        return admin.tester()
                .document("""
                        mutation { createScheduledGame(input: {
                          seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: "2030-07-04T19:00" %s
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(seasonId, redsId, bluesId, kind))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    private String changeKind(String gameId, String kind) {
        return changeKind(admin, gameId, kind);
    }

    private static String changeKind(Account caller, String gameId, String kind) {
        return mutationTypename(caller, "updateGame(input: { id: %s, kind: %s })".formatted(gameId, kind));
    }

    private String kind(String gameId) {
        return game(gameId, "kind");
    }

    @SuppressWarnings("unchecked")
    private <T> T game(String gameId, String field) {
        return (T) admin.tester()
                .document("query { game(id: %s) { %s } }".formatted(gameId, field))
                .execute()
                .path("game")
                .entity(Map.class)
                .get()
                .get(field.split(" ")[0]);
    }

    private List<String> standings() {
        return admin
                .tester()
                .document(
                        "query { league(idOrSlug: \"%s\") { currentSeason { tables { rows { team { name } wins losses } } } } }"
                                .formatted(leagueId))
                .execute()
                .path("league.currentSeason.tables[0].rows")
                .entityList(Map.class)
                .get()
                .stream()
                .map(row -> "%s:%s:%s"
                        .formatted(((Map<?, ?>) row.get("team")).get("name"), row.get("wins"), row.get("losses")))
                .sorted()
                .toList();
    }
}
