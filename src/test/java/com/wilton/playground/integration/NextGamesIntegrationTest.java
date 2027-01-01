package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class NextGamesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Duration IN_TWO_DAYS = Duration.ofDays(2);

    private Account organizer;
    private Account player;
    private Account other;

    @BeforeEach
    void threePeople() {
        organizer = account("next-games-organizer");
        player = account("next-games-player");
        other = account("next-games-other");
    }

    @Nested
    class InALeague {

        private LeagueTestFixtures leagues;
        private String leagueId;
        private String redsId;
        private String gameId;

        @BeforeEach
        void aGameOfTheRedsAndTheBlues() {
            leagues = new LeagueTestFixtures(organizer.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("Next Games"), "Next Games", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            redsId = leagues.createTeam(seasonId, "Reds");
            leagues.addMember(leagueId, player.tester(), player.id());
            leagues.rosterAndCaptain(redsId, leagues.memberId(leagueId, player.id()), player.id());
            gameId = leagues.scheduleGame(seasonId, redsId, leagues.createTeam(seasonId, "Blues"), "PUBLIC");
        }

        @Test
        void aPlayerHasTheirTeamsGame_andWhoeverOnlyRunsTheLeagueHasNone() {
            assertThat(nextGamesOf(player)).containsExactly(gameId);
            assertThat(listed(organizer.tester(), "myGames: true")).containsExactly(gameId);
            assertThat(nextGamesOf(organizer)).isEmpty();
            assertThat(nextGamesOf(other)).isEmpty();
        }

        @Test
        void aCaptainWhoCannotCome_hasItNoMore() {
            change(player, sayCannot(gameId));

            assertThat(nextGamesOf(player)).isEmpty();
        }

        @Test
        void aStandInWhoIsNotOnTheRoster_hasIt() {
            change(organizer, addToTeam(gameId, leagues.sideId(gameId, "Reds"), other.id()));

            assertThat(nextGamesOf(other)).containsExactly(gameId);
        }
    }

    @Nested
    class InAGroup {

        private GroupTestFixtures groups;
        private String groupId;
        private String gameId;

        @BeforeEach
        void aGameOfAGroup() {
            groups = new GroupTestFixtures(organizer.tester());
            groupId = groups.createGroup("Next Games");
            groups.addMember(groupId, player.tester(), player.id());
            gameId = createdGame(
                    organizer,
                    createGame(BASKETBALL, "PUBLIC", IN_TWO_DAYS, null)
                            .replace("visibility: PUBLIC", "groupId: " + groupId));
        }

        @Test
        void aMemberWhoSaidNothing_hasIt_andSomebodyOutsideTheGroupDoesNot() {
            assertThat(nextGamesOf(player)).containsExactly(gameId);
            assertThat(nextGamesOf(other)).isEmpty();
        }

        @Test
        void aMemberWhoComes_hasIt_andOneWhoCannotDoesNot() {
            change(player, sayIn(gameId));
            assertThat(nextGamesOf(player)).containsExactly(gameId);

            change(player, sayCannot(gameId));
            assertThat(nextGamesOf(player)).isEmpty();
        }

        @Test
        void aMemberWhoSaidNothing_hasItAmongAllTheirGames_untilItIsOver_andForGoodOnceTheyCame() {
            assertThat(listed(player.tester(), "myGames: true")).containsExactly(gameId);
            assertThat(listed(other.tester(), "myGames: true")).isEmpty();

            rosters.startIn(gameId, Duration.ofHours(-25));
            assertThat(listed(player.tester(), "myGames: true")).isEmpty();
            rosters.startIn(gameId, Duration.ofHours(-2));
            assertThat(listed(player.tester(), "myGames: true")).containsExactly(gameId);
            hasStatus(gameId, "COMPLETE");
            assertThat(listed(player.tester(), "myGames: true")).isEmpty();
            hasStatus(gameId, "SCHEDULED");
            rosters.startIn(gameId, IN_TWO_DAYS);

            change(player, sayCannot(gameId));
            assertThat(listed(player.tester(), "myGames: true")).isEmpty();
            change(player, sayIn(gameId));
            hasStatus(gameId, "COMPLETE");
            rosters.startIn(gameId, Duration.ofDays(-30));
            assertThat(listed(player.tester(), "myGames: true")).containsExactly(gameId);
        }

        @Test
        void allTheirGames_arePagedWithTheOnesTheySaidNothingTo() {
            String comesTo = aGameOf(player);
            rosters.startIn(gameId, Duration.ofDays(1));

            Map<String, Object> first = page(player.tester(), "myGames: true", "first: 1");
            Object cursor = map(first.get("pageInfo")).get("endCursor");

            assertThat(idsIn(first)).containsExactly(gameId);
            assertThat(idsIn(page(player.tester(), "myGames: true", "first: 1, after: \"%s\"".formatted(cursor))))
                    .containsExactly(comesTo);
        }

        @Test
        void whoeverLeftTheGroup_hasItNoMore() {
            change(player, MemberTestFixtures.leave("groupId", groupId));

            assertThat(nextGamesOf(player)).isEmpty();
        }

        @Test
        void aBlockWithItsOwner_hidesItFromNobodyInTheGroup() {
            block(player, organizer);

            assertThat(nextGamesOf(player)).containsExactly(gameId);
        }
    }

    @Nested
    class OfNobodysLeague {

        @Test
        void whoeverIsIn_isAsked_orWaitsForAPlace_hasIt() {
            String gameId = createdGame(organizer, createGame(BASKETBALL, "PUBLIC", IN_TWO_DAYS, 1));
            assertThat(nextGamesOf(organizer)).containsExactly(gameId);
            assertThat(nextGamesOf(player)).isEmpty();

            invite(gameId, player);
            assertThat(nextGamesOf(player)).as("asked").containsExactly(gameId);

            change(player, sayIn(gameId));
            assertThat(answersOf(gameId)).containsEntry(player.id(), "WAITING");
            assertThat(nextGamesOf(player)).as("waiting").containsExactly(gameId);

            change(player, sayCannot(gameId));
            assertThat(nextGamesOf(player)).isEmpty();
        }

        @Test
        void whoeverOnlyRunsIt_doesNot() {
            comingGame(organizer, BASKETBALL, "PUBLIC", IN_TWO_DAYS, null);

            assertThat(listed(organizer.tester(), "myGames: true")).hasSize(1);
            assertThat(nextGamesOf(organizer)).isEmpty();
        }

        @Test
        void aBlockWithItsOwner_hidesAnInvitation_andNotAGameOneIsIn() {
            String comesTo = aGameOf(organizer);
            change(player, sayIn(comesTo));
            invite(aGameOf(organizer), player);
            assertThat(nextGamesOf(player)).hasSize(2);

            block(organizer, player);

            assertThat(nextGamesOf(player)).containsExactly(comesTo);
        }

        @ParameterizedTest
        @CsvSource({
            "SCHEDULED, 23, true",
            "SCHEDULED, 25, false",
            "IN_PROGRESS, 23, true",
            "IN_PROGRESS, 25, false",
            "COMPLETE, 1, false",
        })
        void aGameThatIsNotOver_leavesADayAfterItsStart(String status, int hoursSinceTheStart, boolean isListed) {
            String gameId = aGameOf(player);
            hasStatus(gameId, status);
            rosters.startIn(gameId, Duration.ofHours(-hoursSinceTheStart));

            assertThat(nextGamesOf(player)).isEqualTo(isListed ? List.of(gameId) : List.of());
        }

        @Test
        void aGameStartedLate_staysForADayFromItsRealStart() {
            String gameId = aGameOf(player);
            hasStatus(gameId, "IN_PROGRESS");
            rosters.startIn(gameId, Duration.ofHours(-25));
            jdbcTemplate.update(
                    "UPDATE game SET started_at = now() - INTERVAL '23 hours' WHERE id = ?", Long.valueOf(gameId));

            assertThat(nextGamesOf(player)).containsExactly(gameId);
        }

        @ParameterizedTest
        @CsvSource({"-48, true", "3, true", "13, false"})
        void aCancelledGame_staysUntilTheEndOfItsDay_whereItIsPlayed(int hoursSinceTheStart, boolean isListed) {
            String gameId = aGameOf(player);
            hasStatus(gameId, "CANCELLED");
            rosters.startIn(gameId, Duration.ofHours(-hoursSinceTheStart));
            jdbcTemplate.update(
                    "UPDATE game SET time_zone = ? WHERE id = ?",
                    whereItIsMidday().getId(),
                    Long.valueOf(gameId));

            assertThat(nextGamesOf(player)).isEqualTo(isListed ? List.of(gameId) : List.of());
        }

        @ParameterizedTest
        @ValueSource(booleans = {false, true})
        void theSoonestIsFirst_acrossPages(boolean reversed) {
            List<String> soonestFirst = new ArrayList<>();
            for (int day = 1; day <= 3; day++) {
                soonestFirst.add(aGameOf(player));
            }
            if (reversed) {
                soonestFirst = soonestFirst.reversed();
            }
            for (int day = 1; day <= 3; day++) {
                rosters.startIn(soonestFirst.get(day - 1), Duration.ofDays(day));
            }

            Map<String, Object> first = page(player.tester(), "expectsMe: true", "first: 2");
            Object cursor = map(first.get("pageInfo")).get("endCursor");
            Map<String, Object> second =
                    page(player.tester(), "expectsMe: true", "first: 2, after: \"%s\"".formatted(cursor));

            assertThat(idsIn(first)).isEqualTo(soonestFirst.subList(0, 2));
            assertThat(idsIn(second)).isEqualTo(soonestFirst.subList(2, 3));
        }

        @Test
        void aVisitor_hasNone() {
            String gameId = aGameOf(player);

            assertThat(listed(graphQlTester, "")).containsExactly(gameId);
            assertThat(listed(graphQlTester, "expectsMe: true")).isEmpty();
        }

        @Test
        void twenty_costAsManyReadsAsOne() {
            aGameOf(player);
            long forOne = readsOfTheNextGames(1);
            for (int more = 0; more < 19; more++) {
                aGameOf(player);
            }

            assertThat(readsOfTheNextGames(20)).isEqualTo(forOne);
        }
    }

    private long readsOfTheNextGames(int expected) {
        return StatementCounter.preparedStatements(
                        () -> assertThat(nextGamesOf(player)).hasSize(expected))
                .count();
    }

    private static String aGameOf(Account owner) {
        return createdGame(owner, createGame(BASKETBALL, "PUBLIC", IN_TWO_DAYS, null));
    }

    private void invite(String gameId, Account person) {
        change(organizer, "sendGameInvitations(input: { gameId: %s, userIds: [%s] })".formatted(gameId, person.id()));
    }

    private void hasStatus(String gameId, String status) {
        jdbcTemplate.update("UPDATE game SET game_status = ? WHERE id = ?", status, Long.valueOf(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private static List<String> nextGamesOf(Account person) {
        return listed(person.tester(), "expectsMe: true");
    }

    private static List<String> listed(GraphQlTester reader, String filter) {
        return idsIn(page(reader, filter, "first: 20"));
    }

    private static Map<String, Object> page(GraphQlTester reader, String filter, String cut) {
        return reader.document("""
                        { games(input: { %s }, sort: [{ field: START_DATE, direction: ASC }], %s) {
                          edges { node { id } } pageInfo { endCursor }
                        } }
                        """.formatted(filter, cut))
                .execute()
                .path("games")
                .entity(MAP)
                .get();
    }

    private static List<String> idsIn(Map<String, Object> page) {
        return listOf(page.get("edges")).stream()
                .map(edge -> (String) map(edge.get("node")).get("id"))
                .toList();
    }
}
