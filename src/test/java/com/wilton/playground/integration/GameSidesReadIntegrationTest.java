package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameSidesReadIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SCORE =
            "score { __typename ... on PointsScore { points } ... on TennisScore { setsWon } }";
    private static final String SIDES = """
            participationType
            sides {
              id name description %s can(action: JOIN)
              athletes { id person { name user { id displayName } } }
            }
            """.formatted(SCORE);

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account organizer;
    private Account athlete;
    private Account visitor;

    @BeforeEach
    void setUpAccounts() {
        organizer = account("sides-organizer");
        athlete = account("sides-athlete");
        visitor = new Account(graphQlTester, null);
    }

    @Nested
    class OfATeamGame {

        private Account member;
        private Account lastMember;
        private Account claimant;
        private Account inABlock;
        private Account stranger;
        private Sides sides;

        @BeforeEach
        void setUpAGameWithEveryKindOfAthlete() {
            member = account("sides-member");
            lastMember = account("sides-last-member");
            claimant = account("sides-claimant");
            inABlock = account("sides-in-a-block");
            stranger = account("sides-stranger");
            sides = plannedTeams(organizer, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
            new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
                rosters.putOnTeam(athlete.id(), sides.first());
                rosters.putOnTeam(member.id(), sides.first());
                rosters.putGuestOnTeam("Dave", organizer.id(), sides.first());
                rosters.putOnTeam(lastMember.id(), sides.first());
                rosters.putGuestOnTeam("Typed Name", organizer.id(), sides.second());
            });
            rosters.giveAnAccount("Typed Name", claimant.id());
            rosters.enterPoints(sides.first(), 21);
            jdbcTemplate.update("UPDATE game_side SET description = 'In red' WHERE id = ?", sides.first());
            block(inABlock, member);
            block(claimant, inABlock);
        }

        @Test
        void everyViewer_readsTheSides_withWhoIsShownToThem() {
            List<Long> home = rosters.placesOn(sides.first());
            List<Long> away = rosters.placesOn(sides.second());
            List<Map<String, Object>> everybodyOnHome = List.of(
                    shown(home.get(0), athlete),
                    shown(home.get(1), member),
                    place(home.get(2), "Dave", null),
                    shown(home.get(3), lastMember));

            for (Account viewer : List.of(athlete, organizer, stranger, visitor)) {
                assertThat(athletesOnEachSide(sidesFor(viewer, sides.gameId())))
                        .containsExactly(everybodyOnHome, List.of(shown(away.getFirst(), claimant)));
            }
            assertThat(athletesOnEachSide(sidesFor(inABlock, sides.gameId())))
                    .containsExactly(
                            List.of(
                                    shown(home.get(0), athlete),
                                    place(home.get(2), "Dave", null),
                                    shown(home.get(3), lastMember),
                                    place(home.get(1), null, null)),
                            List.of(place(away.getFirst(), null, null)));
        }

        @Test
        void everyViewer_readsWhatASideIsCalled_andItsScore_butAVisitorJoinsNone() {
            for (Account viewer : List.of(athlete, organizer, inABlock, stranger, visitor)) {
                List<Map<String, Object>> seen = sidesFor(viewer, sides.gameId());

                assertThat(seen).extracting(side -> side.get("name")).containsExactly("Home", "Away");
                assertThat(seen).extracting(side -> side.get("description")).containsExactly("In red", null);
                assertThat(seen)
                        .extracting(side -> side.get("score"))
                        .containsExactly(Map.of("__typename", "PointsScore", "points", 21), null);
            }
            assertThat(mayJoin(organizer, sides.gameId())).containsExactly(true, true);
            assertThat(mayJoin(visitor, sides.gameId())).containsExactly(false, false);
        }

        @Test
        void aListGivesTheSameSidesAsThePage() {
            Map<String, Object> listed = inABlock.tester()
                    .document("query { games(input: {}, first: 5) { edges { node { %s } } } }".formatted(SIDES))
                    .execute()
                    .path("games.edges[0].node")
                    .entity(MAP)
                    .get();

            assertThat(listed).isEqualTo(gameFor(inABlock, sides.gameId(), SIDES));
        }

        @Test
        void sidesFollowTheirNumber_howeverManyThereAre() {
            rosters.addSide(Long.valueOf(sides.gameId()), 3, "Third");
            rosters.giveLowerIdToTheSecondSide(Long.valueOf(sides.gameId()));
            assertThat(namesOfSides()).containsExactly("Home", "Away", "Third");

            jdbcTemplate.update(
                    "DELETE FROM game_side WHERE game_id = ? AND side_number > 1", Long.valueOf(sides.gameId()));
            assertThat(namesOfSides()).containsExactly("Home");

            jdbcTemplate.update("DELETE FROM game_side WHERE game_id = ?", Long.valueOf(sides.gameId()));
            assertThat(namesOfSides()).isEmpty();
        }

        private List<Object> namesOfSides() {
            return sidesFor(organizer, sides.gameId()).stream()
                    .map(side -> side.get("name"))
                    .toList();
        }
    }

    @Nested
    class OfASinglesGame {

        @Test
        void theOpponentInABlock_hasNoNameAndNoAccount_andNobodyJoinsASide() {
            Sides sides = plannedSingles(organizer, "tennis");
            block(account("planned-opponent"), organizer);

            Map<String, Object> game = gameFor(organizer, sides.gameId(), SIDES);

            assertThat(game).containsEntry("participationType", "INDIVIDUAL");
            assertThat(athletesOnEachSide(sidesIn(game)))
                    .containsExactly(
                            List.of(shown(rosters.placesOn(sides.first()).getFirst(), organizer)),
                            List.of(place(rosters.placesOn(sides.second()).getFirst(), null, null)));
            assertThat(mayJoin(organizer, sides.gameId())).containsExactly(false, false);
        }

        @Test
        void theSideOfSomeoneWhoLeft_keepsItsScore_withoutAnAthlete() {
            String gameId = logTennisSingles(organizer, guest("Dave"), player(athlete), true);
            assertThat(mutationTypename(athlete, rosters.takeOff(sidesOf(gameId).second(), athlete.id())))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);

            List<Map<String, Object>> seen = sidesFor(organizer, gameId);

            assertThat(guestNamesOf(seen.getFirst())).containsExactly("Dave");
            assertThat(seen.getLast())
                    .containsEntry("athletes", List.of())
                    .containsEntry("score", Map.of("__typename", "TennisScore", "setsWon", 0));
        }
    }

    private Map<String, Object> shown(Long placeId, Account account) {
        String displayName = jdbcTemplate.queryForObject(
                "SELECT display_name FROM playground_user WHERE id = ?", String.class, account.id());
        return place(placeId, displayName, Map.of("id", account.id().toString(), "displayName", displayName));
    }

    private static Map<String, Object> place(Long placeId, String name, Map<String, Object> user) {
        Map<String, Object> person = new HashMap<>();
        person.put("name", name);
        person.put("user", user);
        return Map.of("id", placeId.toString(), "person", person);
    }

    private static List<List<Map<String, Object>>> athletesOnEachSide(List<Map<String, Object>> sides) {
        return sides.stream().map(side -> listOf(side.get("athletes"))).toList();
    }

    private static List<Object> mayJoin(Account viewer, String gameId) {
        return sidesFor(viewer, gameId).stream().map(side -> side.get("can")).toList();
    }

    private static List<Map<String, Object>> sidesFor(Account viewer, String gameId) {
        return sidesIn(gameFor(viewer, gameId, SIDES));
    }

    private static List<Map<String, Object>> sidesIn(Map<String, Object> game) {
        return listOf(game.get("sides"));
    }

    private static Map<String, Object> gameFor(Account viewer, String gameId, String selection) {
        return field(body(viewer, "query { game(id: %s) { %s } }".formatted(gameId, selection)), "game");
    }
}
