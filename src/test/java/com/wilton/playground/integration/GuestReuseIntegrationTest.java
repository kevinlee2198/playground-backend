package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GuestReuseIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String GUESTS = """
            query($search: String, $first: Int, $after: String) {
              me {
                guests(search: $search, first: $first, after: $after) {
                  edges { cursor gameCount node { id displayName addedBy { id } } }
                  pageInfo { hasNextPage endCursor }
                }
              }
            }
            """;

    private static Map<String, Object> guests(Account owner, String search, Integer first, String after) {
        return owner.tester()
                .document(GUESTS)
                .variable("search", search)
                .variable("first", first)
                .variable("after", after)
                .execute()
                .path("me.guests")
                .entity(MAP)
                .get();
    }

    private static Map<String, Object> guests(Account owner) {
        return guests(owner, null, null, null);
    }

    private static List<Map<String, Object>> edges(Map<String, Object> page) {
        return ((List<?>) page.get("edges"))
                .stream().map(AbstractGameRecordingIntegrationTest::map).toList();
    }

    private static Map<String, Object> node(Map<String, Object> edge) {
        return map(edge.get("node"));
    }

    private static List<String> names(Map<String, Object> page) {
        return edges(page).stream()
                .map(edge -> (String) node(edge).get("displayName"))
                .toList();
    }

    private static List<String> ids(Map<String, Object> page) {
        return edges(page).stream().map(edge -> (String) node(edge).get("id")).toList();
    }

    private static Map<String, Object> pageInfo(Map<String, Object> page) {
        return map(page.get("pageInfo"));
    }

    private static String plannedBasketballGame(Account owner) {
        String start = Instant.now()
                .plus(Duration.ofDays(7))
                .truncatedTo(ChronoUnit.SECONDS)
                .toString();
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "%s", metadata: { format: FIVE_ON_FIVE }, visibility: PRIVATE
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(start))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static String teamWith(Account owner, String gameId) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team", userIds: [%d] } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId, owner.id()))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    @Test
    void guests_afterLoggingWithANewGuest_listsItWithOneGame() {
        Account logger = account("gr-logger");
        logTennisSingles(logger, me(), guest("Sam"), false);

        Map<String, Object> page = guests(logger);

        assertThat(names(page)).containsExactly("Sam");
        assertThat(edges(page).getFirst()).containsEntry("gameCount", 1);
        assertThat(pageInfo(page)).containsEntry("hasNextPage", false);
    }

    @Test
    void guests_otherOwnersGuests_neverListed() {
        Account ann = account("gr-ann");
        Account bob = account("gr-bob");
        loggedPublic(ann, TENNIS_SINGLES, me(), guest("Annie"));
        loggedPublic(bob, TENNIS_SINGLES, me(), guest("Bobby"));

        assertThat(names(guests(ann))).containsExactly("Annie");
        assertThat(names(guests(bob))).containsExactly("Bobby");
    }

    @Test
    void guests_tiedNamesAcrossThePageBoundary_noRepeatNoSkip() {
        Account logger = account("gr-tied");
        logTennisSingles(logger, me(), guest("Sam"), false);
        logTennisSingles(logger, me(), guest("sam"), false);
        logTennisSingles(logger, me(), guest("SAM"), false);

        Map<String, Object> first = guests(logger, null, 2, null);
        Map<String, Object> second =
                guests(logger, null, 2, (String) pageInfo(first).get("endCursor"));

        assertThat(names(first)).containsExactly("Sam", "sam");
        assertThat(pageInfo(first)).containsEntry("hasNextPage", true);
        assertThat(names(second)).containsExactly("SAM");
        assertThat(pageInfo(second)).containsEntry("hasNextPage", false);
        assertThat(ids(first)).doesNotContainAnyElementsOf(ids(second));
    }

    @Test
    void guests_searchIsCaseInsensitivePrefix() {
        Account logger = account("gr-search");
        logTennisSingles(logger, me(), guest("Samantha"), false);
        logTennisSingles(logger, me(), guest("Asam"), false);
        logTennisSingles(logger, me(), guest("Bob"), false);

        assertThat(names(guests(logger, " sAM ", null, null))).containsExactly("Samantha");
    }

    @Test
    void guests_typoGuestOnADeletedGame_disappears() {
        Account logger = account("gr-typo");
        String gameId = logTennisSingles(logger, me(), guest("Sma"), false);
        assertThat(names(guests(logger, "sm", null, null))).containsExactly("Sma");

        assertThat(mutationTypename(logger, "deleteGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("DeleteGameResponse");

        assertThat(names(guests(logger, "sm", null, null))).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM guest_participant WHERE added_by_user_id = ?", Long.class, logger.id()))
                .isEqualTo(1L);
    }

    @Test
    void guests_addedWithAddGuestToTeamInstanceOnAPlannedGame_listed() {
        Account organizer = account("gr-planner");
        String teamId = teamWith(organizer, plannedBasketballGame(organizer));
        assertThat(mutationTypename(
                        organizer,
                        "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"Dave\" })"
                                .formatted(teamId)))
                .isEqualTo("AddGuestToTeamInstanceResponse");

        Map<String, Object> page = guests(organizer);

        assertThat(names(page)).containsExactly("Dave");
        assertThat(edges(page).getFirst()).containsEntry("gameCount", 1);
    }

    @Test
    void guests_addedByIsTheOwner() {
        Account logger = account("gr-owner");
        logTennisSingles(logger, me(), guest("Sam"), false);

        Map<String, Object> edge = edges(guests(logger)).getFirst();

        assertThat(map(node(edge).get("addedBy"))).containsEntry("id", String.valueOf(logger.id()));
    }

    @Test
    void guests_offsetCursor_badRequest_invalidCursor() {
        Account logger = account("gr-offset");
        logTennisSingles(logger, me(), guest("Sam"), false);
        String offsetCursor = Base64.getEncoder().encodeToString("O_5".getBytes(StandardCharsets.UTF_8));

        logger.tester()
                .document(GUESTS)
                .variable("after", offsetCursor)
                .execute()
                .errors()
                .satisfy(errors -> {
                    assertThat(errors).hasSize(1);
                    assertThat(errors.getFirst().getExtensions()).containsEntry("classification", "BAD_REQUEST");
                    assertThat(errors.getFirst().getMessage()).isEqualTo("Invalid cursor.");
                });
    }
}
