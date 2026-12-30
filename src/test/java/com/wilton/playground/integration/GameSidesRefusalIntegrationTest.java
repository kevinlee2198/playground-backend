package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class GameSidesRefusalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String MISSING = "999999999";

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("participant-refusal-owner");
    }

    @ParameterizedTest
    @MethodSource({"callsThatAdd", "otherCalls"})
    void somethingThatDoesNotExist_isRefused(String call) {
        Places nowhere = new Places(MISSING, MISSING, MISSING, MISSING, MISSING);

        assertRefused(owner, nowhere.in(call, owner.id()));
    }

    @ParameterizedTest
    @MethodSource({"callsThatAdd", "otherCalls"})
    void aHiddenGame_isRefused_andNothingIsSaved(String call) {
        Places hidden = places("PRIVATE");
        Account stranger = account("participant-refusal-stranger");
        List<Map<String, Object>> before = savedAthletes();

        assertRefused(stranger, hidden.in(call, stranger.id()));
        assertRefused(stranger, hidden.in(call, owner.id()));

        assertThat(savedAthletes()).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("callsThatAdd")
    void aBlockInEitherDirection_isAnsweredLikeAPersonWhoDoesNotExist(String call) {
        Places places = places("PUBLIC");
        Account blockedByOwner = account("participant-refusal-blocked");
        Account blockerOfOwner = account("participant-refusal-blocker");
        block(owner, blockedByOwner);
        block(blockerOfOwner, owner);
        List<Map<String, Object>> before = savedAthletes();

        Map<String, Object> missing = refusalWithoutReference(owner, places.in(call, Long.valueOf(MISSING)));

        assertThat(missing).containsEntry("__typename", "RefusedError");
        assertThat(refusalWithoutReference(owner, places.in(call, blockedByOwner.id())))
                .isEqualTo(missing);
        assertThat(refusalWithoutReference(owner, places.in(call, blockerOfOwner.id())))
                .isEqualTo(missing);
        assertThat(savedAthletes()).isEqualTo(before);
    }

    private static Stream<String> callsThatAdd() {
        return Stream.of(
                "addSide(input: { requestId: \"$request\", gameId: $game, name: \"New\", userIds: [$user] })",
                "addAthlete(input: { requestId: \"$request\", gameId: $singles, athlete: { userId: $user } })",
                "addAthlete(input: { requestId: \"$request\", gameId: $game, sideId: $team, athlete: { userId: $user } })");
    }

    private static Stream<String> otherCalls() {
        return Stream.of(
                "removeSide(input: { id: $team })",
                "removeSide(input: { id: $singlesSide })",
                "addAthlete(input: { requestId: \"$request\", gameId: $game, sideId: $team, athlete: { guestName: \"Dave\" } })",
                "moveAthlete(input: { athleteId: $athlete, sideId: $team })",
                "removeAthletes(input: { gameId: $game, athleteIds: [$athlete] })",
                "removeAthletes(input: { gameId: $game, athleteIds: [] })");
    }

    private record Places(String game, String singles, String team, String singlesSide, String athlete) {

        private String in(String call, Long userId) {
            return call.replace("$request", UUID.randomUUID().toString())
                    .replace("$game", game)
                    .replace("$singlesSide", singlesSide)
                    .replace("$singles", singles)
                    .replace("$team", team)
                    .replace("$athlete", athlete)
                    .replace("$user", userId.toString());
        }
    }

    private Places places(String visibility) {
        String game = game(owner, "basketball", "FIVE_ON_FIVE", visibility);
        String singles = game(owner, "tennis", "SINGLES", visibility);
        String team = RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(game, "Team", owner.id()));
        String singlesSide =
                RosterMutations.sideFrom(owner.tester(), RosterMutations.addToSingles(singles, owner.id()));
        String athlete = rosters.placesOn(Long.valueOf(team)).getFirst().toString();
        return new Places(game, singles, team, singlesSide, athlete);
    }

    private static String game(Account creator, String sport, String format, String visibility) {
        Map<String, Object> created = mutation(
                creator,
                "createGame(input: { sport: { %s: { format: %s } }, requestId: \"%s\", localStart: \"2036-04-01T18:00\", timeZone: \"UTC\", visibility: %s })"
                        .formatted(sport, format, UUID.randomUUID(), visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private List<Map<String, Object>> savedAthletes() {
        List<Map<String, Object>> saved = new ArrayList<>(rosters.savedSidesAthletesAndScores());
        saved.addAll(jdbcTemplate.queryForList("SELECT game_id, revision FROM game_revision ORDER BY game_id"));
        return saved;
    }
}
