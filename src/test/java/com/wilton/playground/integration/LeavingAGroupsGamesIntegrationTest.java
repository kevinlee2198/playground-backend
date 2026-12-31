package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.service.SeriesRegulars;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class LeavingAGroupsGamesIntegrationTest extends AbstractSeriesIntegrationTest {

    @Autowired
    private SeriesRegulars seriesRegulars;

    private Account ann;
    private Account ben;

    @BeforeEach
    void setUpMembers() {
        ann = member("ann");
        ben = member("ben");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whoGoes_isTakenOffWithTheirGuest_whoWaitedIsIn_andTheNextGameIsMadeWithoutThem(boolean byThemself) {
        String seriesId = weekly("places: 2");
        String gameId = groups.comingGames(seriesId).getLast();
        does(ann, alwaysIn(seriesId));
        does(ann, addGuestToSingles(gameId, "Sam"));
        says(ben, sayIn(gameId));
        assertThat(waitingIn(gameId)).containsExactly(ben.id());

        if (byThemself) {
            does(ann, MemberTestFixtures.leave("groupId", groupId));
        } else {
            groups.removeMember(groupId, ann.id());
        }

        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
        assertThat(athletesIn(gameId)).isOne();
        does(admin, "deleteGame(input: { id: %s })".formatted(groups.firstGameOwnedBy(admin.id(), seriesId)));
        makeAhead(seriesId);
        assertThat(answersOf(groups.firstGame(seriesId))).isEmpty();
    }

    @Test
    void anAnswerAndAnInvitation_goToo_andWhoComesBackIsNew() {
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);
        does(ann, alwaysIn(seriesId));
        says(ann, sayCannot(games.getFirst()));
        invite(ben, games.getLast());

        does(ann, MemberTestFixtures.leave("groupId", groupId));
        does(ben, MemberTestFixtures.leave("groupId", groupId));
        groups.addMember(groupId, ann.tester(), ann.id());

        assertThat(games).allSatisfy(game -> assertThat(answersOf(game)).isEmpty());
        assertThat(jdbcTemplate.queryForList(
                        "SELECT id FROM game_invitation WHERE game_id = ?", Long.class, Long.valueOf(games.getLast())))
                .isEmpty();
        assertThat(ann.tester()
                        .document("query { group(id: %s) { series(id: %s) { viewerAlwaysIn } } }"
                                .formatted(groupId, seriesId))
                        .execute()
                        .path("group.series.viewerAlwaysIn")
                        .entity(Boolean.class)
                        .get())
                .isFalse();
    }

    @Test
    void aCancelledGame_losesThemToo_butAStartedOneAndAnotherGroupsGameStay() {
        List<String> games = groups.comingGames(weekly("places: 4"));
        String cancelled = games.getFirst();
        String started = games.getLast();
        games.forEach(game -> says(ann, sayIn(game)));
        does(admin, "cancelGame(input: { gameId: %s })".formatted(cancelled));
        does(admin, "startGame(input: { id: %s })".formatted(started));
        String left = groupId;
        groupId = groups.createGroup("Another group");
        groups.addMember(groupId, ann.tester(), ann.id());
        String elsewhere = groups.firstGame(weekly("places: 4"));
        says(ann, sayIn(elsewhere));

        does(ann, MemberTestFixtures.leave("groupId", left));

        assertThat(answersOf(cancelled)).isEmpty();
        assertThat(answersOf(started)).isEqualTo(Map.of(ann.id(), "IN"));
        assertThat(answersOf(elsewhere)).isEqualTo(Map.of(ann.id(), "IN"));
    }

    @Test
    void whoLeavesASinglesGame_takesTheirSideAlong_andTheOpponentKeepsTheirs() {
        String gameId = groups.comingGames(weekly("places: 2")).getLast();
        says(ann, sayIn(gameId));
        says(ben, sayIn(gameId));
        assertThat(sidesIn(gameId)).isEqualTo(2);

        does(ann, MemberTestFixtures.leave("groupId", groupId));

        assertThat(sidesIn(gameId)).isOne();
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
    }

    @Test
    void whoLeavesWhileAGameIsMade_isNotInItEitherWay() throws Exception {
        String leftFirst = weeklyWithOnlyItsFirstGame();
        String madeFirst = weeklyWithOnlyItsFirstGame();
        does(ann, alwaysIn(leftFirst));
        does(ben, alwaysIn(madeFirst));

        whileTheGroupIsBusy(
                () -> mutationTypename(ann, MemberTestFixtures.leave("groupId", groupId)), () -> makeAhead(leftFirst));
        whileTheGroupIsBusy(
                () -> makeAhead(madeFirst), () -> mutationTypename(ben, MemberTestFixtures.leave("groupId", groupId)));

        assertThat(List.of(leftFirst, madeFirst))
                .allSatisfy(seriesId -> assertThat(groups.comingGames(seriesId))
                        .hasSize(2)
                        .allSatisfy(game -> assertThat(answersOf(game)).isEmpty()));
    }

    @Test
    void whoLeavesWhileTheyAnswer_isInNoGameEitherWay() throws Exception {
        String gameId = groups.firstGame(weekly("places: 4"));
        String leave = MemberTestFixtures.leave("groupId", groupId);

        List<String> leftFirst =
                whileTheGroupIsBusy(() -> mutationTypename(ann, leave), () -> mutationTypename(ann, sayIn(gameId)));
        List<String> answeredFirst =
                whileTheGroupIsBusy(() -> mutationTypename(ben, sayIn(gameId)), () -> mutationTypename(ben, leave));

        assertThat(leftFirst).containsExactly("LeaveCommunityResponse", "RefusedError");
        assertThat(answeredFirst).containsExactly("AnswerGameResponse", "LeaveCommunityResponse");
        assertThat(answersOf(gameId)).isEmpty();
    }

    @Test
    void whoLeavesWhileTheyBecomeARegular_isNoneEitherWay() throws Exception {
        String seriesId = weekly("places: 4");
        String leave = MemberTestFixtures.leave("groupId", groupId);

        List<String> leftFirst = whileTheGroupIsBusy(
                () -> mutationTypename(ann, leave), () -> mutationTypename(ann, alwaysIn(seriesId)));
        List<String> regularFirst = whileTheGroupIsBusy(
                () -> mutationTypename(ben, alwaysIn(seriesId)), () -> mutationTypename(ben, leave));

        assertThat(leftFirst).containsExactly("LeaveCommunityResponse", "RefusedError");
        assertThat(regularFirst).containsExactly("SetAlwaysInResponse", "LeaveCommunityResponse");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM series_regular", Long.class))
                .isZero();
        assertThat(groups.comingGames(seriesId))
                .allSatisfy(game -> assertThat(answersOf(game)).isEmpty());
    }

    @Test
    void aGameMadeLater_byTheJobOrByAChange_hasNoPlaceForWhoLeft_wasRemoved_orCameBack() {
        Account cameBack = member("cat");
        Account stayed = member("dan");
        String byTheJob = weeklyWithOnlyItsFirstGame("places: 8");
        String byAChange = weeklyWithOnlyItsFirstGame("places: 8");
        List.of(ann, ben, cameBack, stayed)
                .forEach(person -> List.of(byTheJob, byAChange).forEach(seriesId -> does(person, alwaysIn(seriesId))));

        does(ann, MemberTestFixtures.leave("groupId", groupId));
        groups.removeMember(groupId, ben.id());
        does(cameBack, MemberTestFixtures.leave("groupId", groupId));
        groups.addMember(groupId, cameBack.tester(), cameBack.id());
        makeAhead(byTheJob);
        does(admin, "updateGameSeries(input: { seriesId: %s, name: \"Renamed\" })".formatted(byAChange));

        assertThat(List.of(byTheJob, byAChange))
                .allSatisfy(seriesId -> assertThat(groups.comingGames(seriesId))
                        .hasSize(2)
                        .allSatisfy(game -> assertThat(answersOf(game)).isEqualTo(Map.of(stayed.id(), "IN"))));
    }

    @Test
    void aClosedAccount_isOffAllItsComingGames_inNoGameMadeLater_andAnswersAnewIfItIsKept() {
        String seriesId = weeklyWithOnlyItsFirstGame();
        does(ann, alwaysIn(seriesId));
        says(ben, sayIn(groups.firstGame(seriesId)));
        String pickup = (String) map(mutation(
                                ben,
                                """
                                createGame(input: { sport: %s, requestId: "%s", localStart: "%sT18:00",
                                  timeZone: "UTC", visibility: PUBLIC })
                                """.formatted(TENNIS_SINGLES, UUID.randomUUID(), tomorrow.plusDays(3))
                                        .strip(),
                                """
                                ... on CreateGameResponse { game { id } }
                                """)
                        .get("game"))
                .get("id");
        says(ann, sayIn(pickup));

        seriesRegulars.closeAccount(ann.id());
        makeAhead(seriesId);

        assertThat(answersOf(pickup)).isEqualTo(Map.of(ben.id(), "IN"));
        assertThat(groups.comingGames(seriesId))
                .hasSize(2)
                .allSatisfy(game -> assertThat(answersOf(game)).doesNotContainKey(ann.id()));
        does(ann, alwaysIn(seriesId));
        assertThat(answersOf(groups.firstGame(seriesId))).containsEntry(ann.id(), "IN");
    }

    private long athletesIn(String gameId) {
        return count("game_athlete", gameId);
    }

    private long sidesIn(String gameId) {
        return count("game_side", gameId);
    }

    private long count(String table, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE game_id = ?", Long.class, Long.valueOf(gameId));
    }
}
