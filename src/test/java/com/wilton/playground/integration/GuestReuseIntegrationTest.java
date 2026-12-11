package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class GuestReuseIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String TENNIS_DOUBLES = "{ tennis: { format: DOUBLES } }";
    private static final int GUESTS_PER_GAME = 100;
    private static final int MAX_ROUNDS_TO_MEET = 400;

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

    @Test
    void logGame_reusesAGuest_sameIdOnTheGame_gameCountTwo_oneGuestRow() {
        Account logger = account("gr-reuse");
        logBasketball(logger, named("Hoopers", me()), named("Rivals", guest("Dave")), false);
        Long daveId = onlyGuestId(logger);

        String gameId =
                logBasketball(logger, named("Hoopers", me()), named("Rivals", guestId(daveId), guest("Ann")), false);

        assertThat(guestIdsOn(logger, gameId)).contains(String.valueOf(daveId));
        Map<String, Object> dave = edges(guests(logger, "dave", null, null)).getFirst();
        assertThat(node(dave)).containsEntry("id", String.valueOf(daveId));
        assertThat(dave).containsEntry("gameCount", 2);
        assertThat(guestRowsOf(logger, "Dave")).isEqualTo(1L);
    }

    @Test
    void logGame_reusedGuestInSingles_isTheSide() {
        Account logger = account("gr-singles");
        logTennisSingles(logger, me(), guest("Sam"), false);
        Long samId = onlyGuestId(logger);

        String gameId = logTennisSingles(logger, me(), guestId(samId), false);

        assertThat(guestIdsOn(logger, gameId)).containsExactly(String.valueOf(samId));
        assertThat(edges(guests(logger)).getFirst()).containsEntry("gameCount", 2);
        assertThat(guestRowsOf(logger, "Sam")).isEqualTo(1L);
    }

    @Test
    void logGame_anotherOwnersGuestId_sameAnswerAsAMissingId_nothingSaved() {
        Account owner = account("gr-kim-owner");
        Account copier = account("gr-copier");
        String publicGameId = loggedPublic(owner, TENNIS_SINGLES, me(), guest("Kim"));
        List<String> idsOnThePublicPage = guestIdsOn(copier, publicGameId, tokenOf(owner, publicGameId));
        assertThat(idsOnThePublicPage).hasSize(1);
        Long kimId = Long.parseLong(idsOnThePublicPage.getFirst());
        Long neverExisted = jdbcTemplate.queryForObject("SELECT max(id) FROM guest_participant", Long.class) + 1000;
        long gamesBefore = gameCount();

        Map<String, Object> foreign = logGameResponse(copier, guestId(kimId));
        Map<String, Object> missing = logGameResponse(copier, guestId(neverExisted));

        assertThat(foreign).isEqualTo(missing);
        assertThat(map(map(foreign.get("data")).get("logGame")))
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("field", "sides[1].players[0].guestId")
                .containsEntry("code", "GUEST_NOT_FOUND")
                .containsEntry("message", "This isn't one of your guests.");
        assertThat(foreign.toString()).doesNotContain("Kim");
        assertThat(gameCount()).isEqualTo(gamesBefore);
        assertThat(recordedGameCount(copier)).isZero();
    }

    @Test
    void logGame_ownRsvpGuest_guestNotFound() {
        Account logger = account("gr-rsvp");
        Long rsvpGuestId = jdbcTemplate.queryForObject(
                "INSERT INTO guest_participant (display_name, added_by_user_id, source) VALUES ('Lee', ?, 'RSVP') "
                        + "RETURNING id",
                Long.class,
                logger.id());

        Map<String, Object> answer = logGameRaw(logger, input(logger, TENNIS_SINGLES, me(), guestId(rsvpGuestId)));

        assertThat(answer)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("field", "sides[1].players[0].guestId")
                .containsEntry("code", "GUEST_NOT_FOUND");
        assertThat(recordedGameCount(logger)).isZero();
    }

    @Test
    void logGame_sameGuestOnBothTeams_duplicate_nothingSaved() {
        Account logger = account("gr-both-teams");
        logTennisSingles(logger, me(), guest("Sam"), false);
        Long samId = onlyGuestId(logger);

        Map<String, Object> answer = logGameRaw(
                logger,
                input(
                        logger,
                        TENNIS_DOUBLES,
                        named(null, me(), guestId(samId)),
                        named(null, guestId(samId), guest("Ann"))));

        assertThat(answer)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("field", "sides[1].players[0].guestId")
                .containsEntry("code", "DUPLICATE_PLAYER");
        assertThat(recordedGameCount(logger)).isEqualTo(1L);
        assertThat(guestRowsOf(logger, "Ann")).isZero();
    }

    @Test
    void logGame_reusedGuestsInDoubles_countTowardTheSideSize() {
        Account logger = account("gr-doubles-size");
        logTennisSingles(logger, me(), guest("Kim"), false);
        logTennisSingles(logger, me(), guest("Sam"), false);
        List<String> guestIds = ids(guests(logger));

        Map<String, Object> answer = logGameRaw(
                logger,
                input(
                        logger,
                        TENNIS_DOUBLES,
                        named(
                                null,
                                me(),
                                guestId(Long.parseLong(guestIds.get(0))),
                                guestId(Long.parseLong(guestIds.get(1)))),
                        guest("Ann")));

        assertThat(answer)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("field", "sides[0]")
                .containsEntry("code", "SIDE_SIZE");
        assertThat(recordedGameCount(logger)).isEqualTo(2L);
    }

    @Test
    void logGame_reusedGuest_nobodyNotified() {
        Account logger = account("gr-notify-logger");
        Account friend = account("gr-notify-friend");
        Account bystander = bystanderWithTheIdOfAGuestOf(logger);

        String gameId = loggedGameId(logGameRaw(
                logger,
                input(
                        logger,
                        TENNIS_DOUBLES,
                        named(null, me(), player(friend)),
                        named(null, guestId(bystander.id()), guest("Ann")))));

        assertThat(rowsOf("game_tag", bystander)).isZero();
        assertThat(rowsOf("game_add_notice", bystander)).isZero();
        assertThat(userIdsIn("game_tag", gameId)).containsExactly(friend.id());
        assertThat(userIdsIn("game_add_notice", gameId)).containsExactly(friend.id());
    }

    private Account bystanderWithTheIdOfAGuestOf(Account owner) {
        Account bystander = account("gr-bystander-0");
        for (int round = 1; round <= MAX_ROUNDS_TO_MEET; round++) {
            List<Long> guestIds = guestIdsOwnedBy(owner);
            if (guestIds.contains(bystander.id())) {
                return bystander;
            }
            if (guestIds.isEmpty()) {
                addGuestsOnADeletedGame(owner, 1);
            } else if (guestIds.getLast() < bystander.id()) {
                addGuestsOnADeletedGame(owner, (int) Math.min(GUESTS_PER_GAME, bystander.id() - guestIds.getLast()));
            } else {
                bystander = account("gr-bystander-" + round);
            }
        }
        throw new AssertionError("No guest id met a bystander's account id within " + MAX_ROUNDS_TO_MEET + " rounds.");
    }

    private void addGuestsOnADeletedGame(Account owner, int count) {
        List<LogPlayer> players = IntStream.range(0, count)
                .mapToObj(i -> new LogPlayer(false, "Guest " + i, null, null))
                .toList();
        int half = Math.min(count, GUESTS_PER_GAME / 2);
        LogSide one = new LogSide(null, players.subList(0, half));
        LogSide two = count > half ? new LogSide(null, players.subList(half, count)) : named("Rivals");
        String gameId = loggedGameId(logGameRaw(owner, input(owner, BASKETBALL, one, two)));
        assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("DeleteGameResponse");
    }

    private List<Long> guestIdsOwnedBy(Account owner) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM guest_participant WHERE added_by_user_id = ? ORDER BY id", Long.class, owner.id());
    }

    private long rowsOf(String table, Account account) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, account.id());
    }

    private static Long onlyGuestId(Account owner) {
        List<String> ids = ids(guests(owner));
        assertThat(ids).hasSize(1);
        return Long.parseLong(ids.getFirst());
    }

    private static List<String> guestIdsOn(Account reader, String gameId) {
        return guestIdsOn(reader, gameId, null);
    }

    private static List<String> guestIdsOn(Account reader, String gameId, String token) {
        List<?> nodes = reader.tester()
                .document("""
                        query($id: ID!, $token: String) {
                          game(id: $id, token: $token) {
                            participants(first: 10) {
                              edges { node {
                                ... on TeamInstance { guests { id } }
                                ... on IndividualParticipant { participant { ... on GuestParticipant { id } } }
                              } }
                            }
                          }
                        }
                        """)
                .variable("id", gameId)
                .variable("token", token)
                .execute()
                .path("game.participants.edges[*].node")
                .entityList(Object.class)
                .get();
        List<String> ids = new ArrayList<>();
        for (Object value : nodes) {
            Map<String, Object> participantNode = map(value);
            if (participantNode.get("guests") instanceof List<?> teamGuests) {
                teamGuests.forEach(guest -> ids.add((String) map(guest).get("id")));
            } else if (participantNode.get("participant") instanceof Map<?, ?> participant
                    && participant.get("id") != null) {
                ids.add((String) participant.get("id"));
            }
        }
        return ids;
    }

    private static Map<String, Object> logGameResponse(Account logger, LogSide reused) {
        return logger.tester()
                .document("""
                        mutation {
                          logGame(input: %s) {
                            __typename
                            ... on LogGameResponse { game { id } }
                            ... on InvalidInputError { message field code }
                          }
                        }
                        """.formatted(input(logger, TENNIS_SINGLES, me(), reused)))
                .execute()
                .returnResponse()
                .toMap();
    }

    private static String input(Account logger, String sport, LogSide one, LogSide two) {
        return input(sport, yesterdayInChicago(), side(logger, one, null), side(logger, two, null), "");
    }

    private long gameCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM game", Long.class);
    }

    private long recordedGameCount(Account logger) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game WHERE result_recorded_by_id = ?", Long.class, logger.id());
    }

    private long guestRowsOf(Account owner, String name) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM guest_participant WHERE added_by_user_id = ? AND display_name = ?",
                Long.class,
                owner.id(),
                name);
    }

    private List<Long> userIdsIn(String table, String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM " + table + " WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }
}
