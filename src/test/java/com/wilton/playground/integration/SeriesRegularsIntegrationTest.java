package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SeriesRegularsIntegrationTest extends AbstractSeriesIntegrationTest {

    @Test
    void whoIsAlwaysIn_isInTheGamesThatAreThere_andInEachNewOne() {
        Account ann = member("ann");
        String seriesId = weeklyWithOnlyItsFirstGame();

        does(ann, alwaysIn(seriesId));

        assertThat(answersOf(groups.firstGame(seriesId))).isEqualTo(Map.of(ann.id(), "IN"));
        makeAhead(seriesId);
        assertThat(groups.comingGames(seriesId))
                .hasSize(2)
                .allSatisfy(game -> assertThat(answersOf(game)).isEqualTo(Map.of(ann.id(), "IN")));
    }

    @Test
    void moreRegularsThanPlaces_theLaterOnesWait_inTheOrderInWhichTheyBecameRegulars() {
        List<Account> people = List.of(member("ann"), member("ben"), member("cat"), member("dan"));
        String seriesId = weeklyWithOnlyItsFirstGame("places: 2");
        people.reversed().forEach(person -> does(person, alwaysIn(seriesId)));

        makeAhead(seriesId);

        assertThat(groups.comingGames(seriesId)).hasSize(2).allSatisfy(game -> {
            assertThat(answersOf(game))
                    .containsEntry(people.get(3).id(), "IN")
                    .containsEntry(people.get(2).id(), "IN");
            assertThat(waitingIn(game))
                    .containsExactly(people.get(1).id(), people.get(0).id());
        });
        assertThat(regularsSeenBy(admin, seriesId))
                .containsExactlyElementsOf(
                        people.reversed().stream().map(Account::id).toList());
    }

    @Test
    void anAnswerAlreadyGiven_stays() {
        Account ann = member("ann");
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);
        says(ann, sayCannot(games.getFirst()));

        does(ann, alwaysIn(seriesId));
        assertThat(answersOf(games.getFirst())).isEqualTo(Map.of(ann.id(), "OUT"));
        assertThat(answersOf(games.getLast())).isEqualTo(Map.of(ann.id(), "IN"));

        says(ann, sayCannot(games.getLast()));
        does(ann, alwaysIn(seriesId));
        assertThat(answersOf(games.getLast())).isEqualTo(Map.of(ann.id(), "OUT"));
        assertThat(isAlwaysIn(ann, seriesId)).isTrue();
    }

    @Test
    void whoTakesItBack_keepsTheirPlaces_andIsNotInTheNextGame() {
        Account ann = member("ann");
        String seriesId = weeklyWithOnlyItsFirstGame();
        does(ann, alwaysIn(seriesId));

        does(ann, notAlwaysIn(seriesId));
        does(ann, notAlwaysIn(seriesId));
        makeAhead(seriesId);

        List<String> games = groups.comingGames(seriesId);
        assertThat(answersOf(games.getFirst())).isEqualTo(Map.of(ann.id(), "IN"));
        assertThat(answersOf(games.getLast())).isEmpty();
        assertThat(isAlwaysIn(ann, seriesId)).isFalse();
    }

    @Test
    void anInvitationToAGame_isAcceptedByBeingAlwaysIn() {
        Account ann = member("ann");
        String seriesId = weeklyWithOnlyItsFirstGame();
        String gameId = groups.firstGame(seriesId);
        invite(ann, gameId);

        does(ann, alwaysIn(seriesId));

        assertThat(jdbcTemplate.queryForList(
                        "SELECT status FROM game_invitation WHERE game_id = ?", String.class, Long.valueOf(gameId)))
                .containsExactly("ACCEPTED");
    }

    @Test
    void anAdministrator_endsItForAMember_butCannotStartItForThem() {
        Account ann = member("ann");
        Account ben = member("ben");
        String seriesId = weekly("places: 4");
        String annsMemberId = groups.memberId(groupId, ann.id());
        does(ann, alwaysIn(seriesId));

        assertRefused(ben, forMember(seriesId, false, annsMemberId));
        assertThat(isAlwaysIn(ann, seriesId)).isTrue();
        does(admin, forMember(seriesId, false, annsMemberId));
        assertThat(isAlwaysIn(ann, seriesId)).isFalse();
        assertRefused(admin, forMember(seriesId, true, annsMemberId));
        assertRefused(admin, forMember(seriesId, false, groups.addTypedName(groupId, "Sam")));
        assertThat(isAlwaysIn(ann, seriesId)).isFalse();
    }

    @Test
    void aStranger_andAnybodyOnceItEndedOrTheGroupIsArchived_isRefused() {
        Account ann = member("ann");
        Account stranger = account("series-stranger-" + UUID.randomUUID());
        String seriesId = weekly("places: 4");
        assertThat(mayBeAlwaysIn(ann, seriesId)).isTrue();
        assertRefused(stranger, alwaysIn(seriesId));

        String ended = weekly("places: 4");
        jdbcTemplate.update(
                "UPDATE game_series SET first_day = ?, last_day = ? WHERE id = ?",
                tomorrow.minusDays(8),
                tomorrow.minusDays(2),
                Long.valueOf(ended));
        assertThat(mayBeAlwaysIn(ann, ended)).isFalse();
        assertRefused(ann, alwaysIn(ended));

        does(admin, "archiveGroup(groupId: %s)".formatted(groupId));
        assertThat(mayBeAlwaysIn(ann, seriesId)).isFalse();
        assertRefused(ann, alwaysIn(seriesId));
    }

    @Test
    void onlyAnAdministrator_seesWhoIsAlwaysIn_andMayChangeTheSeries() {
        Account ann = member("ann");
        String seriesId = weekly("places: 4");
        does(ann, alwaysIn(seriesId));

        assertThat(regularsSeenBy(admin, seriesId)).containsExactly(ann.id());
        assertThat(regularsSeenBy(ann, seriesId)).isEmpty();
        assertThat(seen(admin, seriesId, "can(action: UPDATE)")).containsEntry("can", true);
        assertThat(seen(ann, seriesId, "can(action: UPDATE)")).containsEntry("can", false);
    }

    @Test
    void whoBecomesARegularWhileAGameIsMade_isInItEitherWay() throws Exception {
        Account ann = member("ann");
        String regularFirst = weeklyWithOnlyItsFirstGame();
        String madeFirst = weeklyWithOnlyItsFirstGame();

        whileTheSeriesIsBusy(
                regularFirst, () -> mutationTypename(ann, alwaysIn(regularFirst)), () -> makeAhead(regularFirst));
        whileTheSeriesIsBusy(madeFirst, () -> makeAhead(madeFirst), () -> mutationTypename(ann, alwaysIn(madeFirst)));

        assertThat(List.of(regularFirst, madeFirst))
                .allSatisfy(seriesId -> assertThat(groups.comingGames(seriesId))
                        .hasSize(2)
                        .allSatisfy(game -> assertThat(answersOf(game)).isEqualTo(Map.of(ann.id(), "IN"))));
    }

    @Test
    void aPlaceTakenByAnAnswer_isNotTakenAgainByARegular() {
        Account ann = member("ann");
        Account ben = member("ben");
        String seriesId = weekly("places: 1");
        String gameId = groups.comingGames(seriesId).getLast();
        says(ben, sayIn(gameId));

        does(ann, alwaysIn(seriesId));
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN", ann.id(), "WAITING"));

        says(ben, sayCannot(gameId));
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "OUT", ann.id(), "IN"));
    }

    @Test
    void whatAPageShowsOfTheRegulars_costsTheSameForOneSeriesAndForMany() {
        Account ann = member("ann");
        does(ann, alwaysIn(weekly("places: 4")));
        long forOne = statementsForTheRegulars();
        for (int more = 0; more < 3; more++) {
            does(ann, alwaysIn(weekly("places: 4")));
        }

        assertThat(statementsForTheRegulars()).isEqualTo(forOne);
    }

    private long statementsForTheRegulars() {
        return StatementCounter.preparedStatements(() -> admin.tester()
                        .document("""
                                query { group(id: %s) { gameSeries(first: 10) { edges { node {
                                  viewerAlwaysIn can(action: ALWAYS_IN) regulars { id person { name } }
                                } } } } }
                                """.formatted(groupId))
                        .execute()
                        .path("group.gameSeries.edges[*].node.regulars[*].id")
                        .entityList(String.class)
                        .satisfies(ids -> assertThat(ids).isNotEmpty()))
                .count();
    }

    private static String forMember(String seriesId, boolean alwaysIn, String memberId) {
        return "setAlwaysIn(seriesId: %s, alwaysIn: %s, memberId: %s)".formatted(seriesId, alwaysIn, memberId);
    }

    private boolean isAlwaysIn(Account person, String seriesId) {
        return (Boolean) seen(person, seriesId, "viewerAlwaysIn").get("viewerAlwaysIn");
    }

    private boolean mayBeAlwaysIn(Account person, String seriesId) {
        return (Boolean) seen(person, seriesId, "can(action: ALWAYS_IN)").get("can");
    }

    private List<Long> regularsSeenBy(Account viewer, String seriesId) {
        return listOf(seen(viewer, seriesId, "regulars { person { user { id } } }")
                        .get("regulars"))
                .stream()
                .map(member -> map(map(member.get("person")).get("user")).get("id"))
                .map(id -> Long.valueOf((String) id))
                .toList();
    }

    private Map<String, Object> seen(Account viewer, String seriesId, String fields) {
        return viewer.tester()
                .document("query { group(id: %s) { series(id: %s) { %s } } }".formatted(groupId, seriesId, fields))
                .execute()
                .path("group.series")
                .entity(MAP)
                .get();
    }
}
