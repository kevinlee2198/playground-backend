package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * End-to-end coverage for PR 10's RSVPs against real Cerbos policies: the capped waitlist with
 * parties, materialization promoting YES RSVPs and guests (deferred from PR 9), post-
 * materialization withdrawal with the participant swap, standing RSVPs, skip dates, cap changes,
 * the start-instant cutoff, and non-member / departure handling.
 */
class OccurrenceRsvpIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private HttpGraphQlTester admin;
    private HttpGraphQlTester maya;
    private HttpGraphQlTester bob;
    private HttpGraphQlTester carol;
    private HttpGraphQlTester dave;
    private HttpGraphQlTester stranger;
    private Long mayaId;
    private Long bobId;
    private Long carolId;
    private Long daveId;
    private String groupId;

    /** Today's occurrence starts two hours from now, so it is open for RSVPs and materializable. */
    private ZonedDateTime anchor;

    private LocalDate today;

    @BeforeEach
    void setUpGroup() {
        admin = provisionedTester("rsvp-admin");
        maya = provisionedTester("rsvp-maya");
        mayaId = getCurrentUserId(maya);
        bob = provisionedTester("rsvp-bob");
        bobId = getCurrentUserId(bob);
        carol = provisionedTester("rsvp-carol");
        carolId = getCurrentUserId(carol);
        dave = provisionedTester("rsvp-dave");
        daveId = getCurrentUserId(dave);
        stranger = provisionedTester("rsvp-stranger");

        groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "Friday Tennis", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        for (Long userId : List.of(mayaId, bobId, carolId, daveId)) {
            addMember(userId);
        }
        anchor = ZonedDateTime.now(NEW_YORK).plusHours(2).withSecond(0).withNano(0);
        today = anchor.toLocalDate();
    }

    // ============================================================================
    // Scenarios
    // ============================================================================

    @Test
    void singlesSeries_waitlistWithParties_materializationPromotesYesAndGuests_withdrawalSwapsTheRoster() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 3, anchor);

        answer(maya, seriesId, today, "YES", null, "YES", false);
        answer(bob, seriesId, today, "YES", "Alice", "YES", false); // party of two fills the cap
        answer(carol, seriesId, today, "YES", null, "WAITLIST", true);
        answer(dave, seriesId, today, "YES", "Eve", "WAITLIST", true);

        // Maya drops: the oldest party that fits is Carol (1 slot); Dave's party of two must wait.
        answer(maya, seriesId, today, "NO", null, "NO", false);
        assertThat(myStatus(carol, seriesId, today)).isEqualTo("YES");
        assertThat(myStatus(dave, seriesId, today)).isEqualTo("WAITLIST");

        String gameId = materialize(admin, seriesId, today);
        assertThat(participantLabels(admin, gameId))
                .containsExactlyInAnyOrder("user:" + bobId, "guest:Alice", "user:" + carolId);
        assertThat(rsvpSummary(maya, gameId))
                .containsExactlyInAnyOrder(mayaId + ":NO", bobId + ":YES", carolId + ":YES", daveId + ":WAITLIST");

        // Frozen: no more upserts, only withdrawal.
        dave.document(upsertDocument(seriesId, today, "NO", null))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("OccurrenceAlreadyMaterializedError");

        // Bob withdraws with Alice; Dave's party (with Eve) is promoted into the game.
        bob.document("""
                        mutation {
                          withdrawFromOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                            ... on WithdrawFromOccurrenceResponse { rsvp { status } promotedUser { id } }
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("withdrawFromOccurrence.rsvp.status")
                .entity(String.class)
                .isEqualTo("NO")
                .path("withdrawFromOccurrence.promotedUser.id")
                .entity(String.class)
                .isEqualTo(daveId.toString());
        assertThat(participantLabels(admin, gameId))
                .containsExactlyInAnyOrder("user:" + carolId, "user:" + daveId, "guest:Eve");
        assertThat(rsvpSummary(maya, gameId))
                .containsExactlyInAnyOrder(mayaId + ":NO", bobId + ":NO", carolId + ":YES", daveId + ":YES");
    }

    @Test
    void teamSeries_materializesParticipantLess_withdrawalLeavesTheTeamAndStillPromotes() {
        String seriesId = createSeries("BASKETBALL", "basketball: { format: FIVE_ON_FIVE, periods: 4 }", 1, anchor);
        answer(maya, seriesId, today, "YES", null, "YES", false);
        answer(bob, seriesId, today, "YES", null, "WAITLIST", true);

        String gameId = materialize(admin, seriesId, today);
        assertThat(participantLabels(admin, gameId)).isEmpty();

        // The admin forms a team on game day and puts Maya on it.
        String teamInstanceId = admin.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Shirts" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        admin.document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(teamInstanceId, mayaId))
                .execute()
                .path("addUserToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddUserToTeamInstanceResponse");
        assertThat(roster(admin, gameId)).containsExactly(mayaId.toString());

        maya.document("""
                        mutation {
                          withdrawFromOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on WithdrawFromOccurrenceResponse { promotedUser { id } }
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("withdrawFromOccurrence.promotedUser.id")
                .entity(String.class)
                .isEqualTo(bobId.toString());
        assertThat(participantLabels(admin, gameId)).isEmpty();
        assertThat(roster(admin, gameId)).isEmpty();
        assertThat(rsvpSummary(bob, gameId)).containsExactlyInAnyOrder(mayaId + ":NO", bobId + ":YES");
    }

    @Test
    void departure_withdrawsAFrozenYesFromAFutureSinglesGame_promotingIntoTheRoster() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 2, anchor);
        answer(maya, seriesId, today, "YES", "Alice", "YES", false);
        answer(bob, seriesId, today, "YES", null, "WAITLIST", true);
        String gameId = materialize(admin, seriesId, today);
        assertThat(participantLabels(admin, gameId)).containsExactlyInAnyOrder("user:" + mayaId, "guest:Alice");

        admin.document("""
                        mutation {
                          removeGroupMember(input: { groupId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, mayaId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");

        // Maya's party is off the roster; Bob was promoted and added as the system user.
        assertThat(participantLabels(admin, gameId)).containsExactly("user:" + bobId);
        assertThat(rsvpSummary(bob, gameId)).containsExactlyInAnyOrder(mayaId + ":NO", bobId + ":YES");
    }

    @Test
    void standingRsvp_derivesTwoWeeks_explicitAnswersWin_removeRevertsToTheDefault() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", null, anchor);
        LocalDate nextWeek = today.plusWeeks(1);
        // The sweep derives [sweepToday, sweepToday + 14d] in the group timezone. Late in the
        // evening the anchor (now + 2h) is already tomorrow, and the third occurrence falls out.
        LocalDate sweepToday = LocalDate.now(NEW_YORK);
        LocalDate windowEnd = sweepToday.plusDays(14);
        int derived = today.plusWeeks(2).isAfter(windowEnd) ? 2 : 3;

        maya.document("""
                        mutation {
                          upsertStandingRsvp(input: { seriesId: %s, defaultStatus: YES }) { __typename }
                        }
                        """.formatted(seriesId))
                .execute()
                .path("upsertStandingRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertStandingRsvpResponse");
        assertThat(myRsvps(maya, seriesId, today, windowEnd))
                .containsExactlyElementsOf(Collections.nCopies(derived, "YES/STANDING_DERIVED"));

        // An explicit NO on today survives a standing change; the derived rows follow it.
        answer(maya, seriesId, today, "NO", null, "NO", false);
        maya.document("""
                        mutation {
                          upsertStandingRsvp(input: { seriesId: %s, defaultStatus: MAYBE }) { __typename }
                        }
                        """.formatted(seriesId)).execute();
        List<String> afterChange = new ArrayList<>(List.of("NO/EXPLICIT"));
        afterChange.addAll(Collections.nCopies(derived - 1, "MAYBE/STANDING_DERIVED"));
        assertThat(myRsvps(maya, seriesId, today, windowEnd)).containsExactlyElementsOf(afterChange);

        // Removing a covered answer resets it to the default rather than leaving a gap.
        maya.document("""
                        mutation {
                          removeOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on RemoveOccurrenceRsvpResponse { rsvp { status source } }
                          }
                        }
                        """.formatted(seriesId, nextWeek))
                .execute()
                .path("removeOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo("MAYBE")
                .path("removeOccurrenceRsvp.rsvp.source")
                .entity(String.class)
                .isEqualTo("STANDING_DERIVED");

        maya.document("""
                        mutation { removeStandingRsvp(seriesId: %s) { ... on RemoveStandingRsvpResponse { removed } } }
                        """.formatted(seriesId))
                .execute()
                .path("removeStandingRsvp.removed")
                .entity(Boolean.class)
                .isEqualTo(true);
        List<String> afterRemoval = new ArrayList<>(List.of("NO/EXPLICIT"));
        afterRemoval.addAll(Collections.nCopies(derived - 1, "-"));
        assertThat(myRsvps(maya, seriesId, today, windowEnd)).containsExactlyElementsOf(afterRemoval);
        maya.document("""
                        query { group(idOrSlug: "%s") { gameSeries(first: 1) { edges { node { myStandingRsvp { id } } } } } }
                        """.formatted(groupId))
                .execute()
                .path("group.gameSeries.edges[0].node.myStandingRsvp")
                .valueIsNull();
    }

    @Test
    void skipDate_setsRsvpsAside_restoreDrainsTheWaitlistAfterACapRaise_materializedCannotBeSkipped() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 1, anchor);
        answer(maya, seriesId, today, "YES", null, "YES", false);
        answer(bob, seriesId, today, "YES", null, "WAITLIST", true);

        skipDate(seriesId, today, "add", "AddGameSeriesSkipDateResponse");
        assertThat(rsvpSummaryForOccurrence(maya, seriesId, today)).isEmpty();
        assertThat(myStatus(maya, seriesId, today)).isNull();

        admin.document("""
                        mutation { updateGameSeries(input: { seriesId: %s, maxParticipants: 2 }) { __typename } }
                        """.formatted(seriesId))
                .execute()
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameSeriesResponse");

        skipDate(seriesId, today, "remove", "RemoveGameSeriesSkipDateResponse");
        assertThat(rsvpSummaryForOccurrence(maya, seriesId, today))
                .containsExactlyInAnyOrder(mayaId + ":YES", bobId + ":YES");

        materialize(admin, seriesId, today);
        skipDate(seriesId, today, "add", "OccurrenceAlreadyMaterializedError");
    }

    @Test
    void loweredCap_appliesByAttrition() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 3, anchor);
        answer(maya, seriesId, today, "YES", null, "YES", false);
        answer(bob, seriesId, today, "YES", null, "YES", false);
        answer(carol, seriesId, today, "YES", null, "YES", false);
        answer(dave, seriesId, today, "YES", null, "WAITLIST", true);

        admin.document("""
                        mutation { updateGameSeries(input: { seriesId: %s, maxParticipants: 2 }) { __typename } }
                        """.formatted(seriesId)).execute();

        answer(maya, seriesId, today, "NO", null, "NO", false);
        assertThat(myStatus(dave, seriesId, today)).isEqualTo("WAITLIST"); // 2 YES = cap, no room yet
        answer(bob, seriesId, today, "NO", null, "NO", false);
        assertThat(myStatus(dave, seriesId, today)).isEqualTo("YES");
    }

    @Test
    void nonMembersAreNotFound_andDepartureDropsRsvpsWithPromotion_evenAcrossASkippedDate() {
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 1, anchor);
        LocalDate nextWeek = today.plusWeeks(1);

        stranger.document(upsertDocument(seriesId, today, "YES", null))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("GameSeriesNotFoundError");

        answer(maya, seriesId, today, "YES", null, "YES", false);
        answer(bob, seriesId, today, "YES", null, "WAITLIST", true);
        answer(maya, seriesId, nextWeek, "YES", null, "YES", false);
        skipDate(seriesId, nextWeek, "add", "AddGameSeriesSkipDateResponse");

        admin.document("""
                        mutation {
                          removeGroupMember(input: { groupId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, mayaId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");

        assertThat(myStatus(bob, seriesId, today)).isEqualTo("YES");
        assertThat(rsvpSummaryForOccurrence(bob, seriesId, today)).containsExactly(bobId + ":YES");
        skipDate(seriesId, nextWeek, "remove", "RemoveGameSeriesSkipDateResponse");
        assertThat(rsvpSummaryForOccurrence(bob, seriesId, nextWeek)).isEmpty();
    }

    @Test
    void startedOccurrence_rejectsRsvpWrites() {
        ZonedDateTime started =
                ZonedDateTime.now(NEW_YORK).minusHours(1).withSecond(0).withNano(0);
        String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", null, started);

        maya.document(upsertDocument(seriesId, started.toLocalDate(), "YES", null))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("OccurrenceAlreadyStartedError");
    }

    /**
     * Guards: materialization and waitlist promotion add players as system paths, so a block between the added
     * member and the materializer or the game's owner never stops the add. Only user-initiated direct adds refuse
     * blocked accounts.
     */
    @Nested
    class BlocksDoNotStopSystemAdds {

        @Test
        void materialization_addsAYesMemberWhoBlockedTheMaterializer() {
            String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", null, anchor);
            block(maya, getCurrentUserId(admin));
            answer(maya, seriesId, today, "YES", null, "YES", false);

            String gameId = materialize(admin, seriesId, today);

            assertThat(participantLabels(admin, gameId)).contains("user:" + mayaId);
        }

        @Test
        void waitlistPromotion_addsAMemberWhoBlockedTheGameOwner() {
            String seriesId = createSeries("TENNIS", "tennis: { format: SINGLES, bestOf: 3 }", 1, anchor);
            answer(maya, seriesId, today, "YES", null, "YES", false);
            answer(dave, seriesId, today, "YES", null, "WAITLIST", true);
            block(dave, getCurrentUserId(admin));
            String gameId = materialize(admin, seriesId, today);

            maya.document("""
                            mutation {
                              withdrawFromOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                                ... on WithdrawFromOccurrenceResponse { promotedUser { id } }
                              }
                            }
                            """.formatted(seriesId, today))
                    .execute()
                    .path("withdrawFromOccurrence.promotedUser.id")
                    .entity(String.class)
                    .isEqualTo(daveId.toString());
            assertThat(participantLabels(admin, gameId)).contains("user:" + daveId);
        }

        private void block(HttpGraphQlTester tester, Long userId) {
            tester.document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(userId))
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockUserResponse");
        }
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private void addMember(Long userId) {
        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                        }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    /** Weekly on {@code firstOccurrence}'s weekday and wall-clock time, anchored two weeks back. */
    private String createSeries(String sport, String defaults, Integer cap, ZonedDateTime firstOccurrence) {
        String dtstart = firstOccurrence.minusWeeks(2).toInstant().toString();
        return admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, recurrence: {}, dtstart: "%s", durationMinutes: 60,
                            sportType: %s, gameDefaults: { %s }%s
                          }) {
                            __typename
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(
                                groupId, dtstart, sport, defaults, cap == null ? "" : ", maxParticipants: " + cap))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private static String upsertDocument(String seriesId, LocalDate date, String answer, String guestName) {
        return """
                mutation {
                  upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s", answer: %s%s }) {
                    __typename
                    ... on UpsertOccurrenceRsvpResponse { wasWaitlisted rsvp { status } }
                  }
                }
                """.formatted(seriesId, date, answer, guestName == null ? "" : ", guestName: \"" + guestName + "\"");
    }

    private void answer(
            HttpGraphQlTester tester,
            String seriesId,
            LocalDate date,
            String answer,
            String guestName,
            String expectedStatus,
            boolean expectedWaitlisted) {
        tester.document(upsertDocument(seriesId, date, answer, guestName))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertOccurrenceRsvpResponse")
                .path("upsertOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo(expectedStatus)
                .path("upsertOccurrenceRsvp.wasWaitlisted")
                .entity(Boolean.class)
                .isEqualTo(expectedWaitlisted);
    }

    private String materialize(HttpGraphQlTester tester, String seriesId, LocalDate date) {
        return tester.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, date))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
    }

    private void skipDate(String seriesId, LocalDate date, String verb, String expectedTypename) {
        String mutation = verb + "GameSeriesSkipDate";
        admin.document("""
                        mutation { %s(input: { seriesId: %s, date: "%s" }) { __typename } }
                        """.formatted(mutation, seriesId, date))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    private String occurrenceQuery(String seriesId, LocalDate from, LocalDate to) {
        return """
                query {
                  group(idOrSlug: "%s") {
                    gameSeries(first: 10) { edges { node { id
                      upcomingOccurrences(from: "%s", to: "%s") {
                        localOccurrenceDate
                        rsvps { user { id } status }
                        myRsvp { status source }
                      }
                    } } }
                  }
                }
                """.formatted(groupId, from, to);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> occurrences(
            HttpGraphQlTester tester, String seriesId, LocalDate from, LocalDate to) {
        return (List<Map<String, Object>>) (List<?>) tester.document(occurrenceQuery(seriesId, from, to))
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences")
                .entityList(Map.class)
                .get();
    }

    @SuppressWarnings("unchecked")
    private static String myRsvpOf(Map<String, Object> occurrence, boolean withSource) {
        Map<String, Object> mine = (Map<String, Object>) occurrence.get("myRsvp");
        if (mine == null) {
            return null;
        }
        return withSource ? mine.get("status") + "/" + mine.get("source") : (String) mine.get("status");
    }

    /** The viewer's status on {@code date}, or null when they have no RSVP. */
    private String myStatus(HttpGraphQlTester tester, String seriesId, LocalDate date) {
        return myRsvpOf(occurrences(tester, seriesId, date, date).getFirst(), false);
    }

    /** "status/source" per occurrence in the window, "-" where the viewer has no RSVP. */
    private List<String> myRsvps(HttpGraphQlTester tester, String seriesId, LocalDate from, LocalDate to) {
        List<String> result = new ArrayList<>();
        for (Map<String, Object> occurrence : occurrences(tester, seriesId, from, to)) {
            String mine = myRsvpOf(occurrence, true);
            result.add(mine == null ? "-" : mine);
        }
        return result;
    }

    /** "userId:status" for every RSVP on the occurrence. */
    @SuppressWarnings("unchecked")
    private List<String> rsvpSummaryForOccurrence(HttpGraphQlTester tester, String seriesId, LocalDate date) {
        return summarize((List<Map<String, Object>>)
                occurrences(tester, seriesId, date, date).getFirst().get("rsvps"));
    }

    /** "userId:status" for the frozen list on a materialized game, read via {@code Game.sourceOccurrence}. */
    @SuppressWarnings("unchecked")
    private List<String> rsvpSummary(HttpGraphQlTester tester, String gameId) {
        return summarize((List<Map<String, Object>>) (List<?>) tester.document("""
                        query { game(id: %s) { sourceOccurrence { rsvps { user { id } status } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.sourceOccurrence.rsvps")
                .entityList(Map.class)
                .get());
    }

    @SuppressWarnings("unchecked")
    private static List<String> summarize(List<Map<String, Object>> rsvps) {
        List<String> result = new ArrayList<>();
        for (Map<String, Object> rsvp : rsvps) {
            result.add(((Map<String, Object>) rsvp.get("user")).get("id") + ":" + rsvp.get("status"));
        }
        return result;
    }

    /** User ids on every team instance of the game. */
    @SuppressWarnings("unchecked")
    private List<String> roster(HttpGraphQlTester tester, String gameId) {
        List<Map<String, Object>> edges = (List<Map<String, Object>>) (List<?>) tester.document("""
                        query {
                          game(id: %s) {
                            participants(first: 20) { edges { node { ... on TeamInstance { roster { id } } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges")
                .entityList(Map.class)
                .get();
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> edge : edges) {
            Map<String, Object> node = (Map<String, Object>) edge.get("node");
            List<Map<String, Object>> roster = (List<Map<String, Object>>) node.get("roster");
            if (roster != null) {
                for (Map<String, Object> user : roster) {
                    ids.add((String) user.get("id"));
                }
            }
        }
        return ids;
    }

    /** "user:<id>" / "guest:<name>" for every individual participant on the game. */
    @SuppressWarnings("unchecked")
    private List<String> participantLabels(HttpGraphQlTester tester, String gameId) {
        List<Map<String, Object>> edges = (List<Map<String, Object>>) (List<?>) tester.document("""
                        query {
                          game(id: %s) {
                            participants(first: 20) { edges { node { ... on IndividualParticipant {
                              participant { __typename ... on User { id } ... on GuestParticipant { displayName } }
                            } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges")
                .entityList(Map.class)
                .get();
        List<String> labels = new ArrayList<>();
        for (Map<String, Object> edge : edges) {
            Map<String, Object> node = (Map<String, Object>) edge.get("node");
            Map<String, Object> participant = (Map<String, Object>) node.get("participant");
            if (participant == null) {
                continue; // a TeamInstance node
            }
            labels.add(
                    "User".equals(participant.get("__typename"))
                            ? "user:" + participant.get("id")
                            : "guest:" + participant.get("displayName"));
        }
        return labels;
    }
}
