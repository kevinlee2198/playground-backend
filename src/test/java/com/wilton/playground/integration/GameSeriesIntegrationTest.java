package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * End-to-end coverage for PR 9's casual GameSeries flow against real Cerbos policies: series
 * lifecycle + occurrence math, member materialization (idempotent), group-aware game reads
 * (point check + both query-plan paths), a non-materializing group admin building game-day teams
 * with a guest, and the archive cascade. RSVP-dependent promotion is PR 10's integration scope.
 */
class GameSeriesIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester otherMember;
    private HttpGraphQlTester stranger;
    private Long memberId;
    private Long otherMemberId;
    private String groupId;
    private LocalDate today;

    @BeforeEach
    void setUpGroup() {
        admin = authenticatedTester("series-admin");
        provisionUser(admin);
        member = authenticatedTester("series-member");
        provisionUser(member);
        memberId = getCurrentUserId(member);
        otherMember = authenticatedTester("series-other-member");
        provisionUser(otherMember);
        otherMemberId = getCurrentUserId(otherMember);
        stranger = authenticatedTester("series-stranger");
        provisionUser(stranger);

        groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "Weekly Hoops", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        addMember(memberId);
        addMember(otherMemberId);
        today = LocalDate.now(NEW_YORK);
    }

    private void addMember(Long userId) {
        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) {
                            __typename
                          }
                        }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    /** Weekly on today's weekday at 18:00 New York, anchored two weeks back. */
    private String createBasketballSeries(HttpGraphQlTester tester, String expectedTypename) {
        String dtstart = ZonedDateTime.of(today.minusWeeks(2), LocalTime.of(18, 0), NEW_YORK)
                .toInstant()
                .toString();
        var response = tester.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Run", rrule: "FREQ=WEEKLY", dtstart: "%s",
                            durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            __typename
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, dtstart)).execute();
        response.path("createGameSeries.__typename").entity(String.class).isEqualTo(expectedTypename);
        return "CreateGameSeriesResponse".equals(expectedTypename)
                ? response.path("createGameSeries.series.id")
                        .entity(String.class)
                        .get()
                : null;
    }

    private String materialize(HttpGraphQlTester tester, String seriesId, LocalDate date, boolean expectCreated) {
        return tester.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                            ... on CreateGameFromSeriesOccurrenceResponse { created game { id } }
                          }
                        }
                        """.formatted(seriesId, date))
                .execute()
                .path("createGameFromSeriesOccurrence.created")
                .entity(Boolean.class)
                .isEqualTo(expectCreated)
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
    }

    @Test
    void seriesLifecycle_occurrences_skipDates_andAdminOnlyWrites() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        // Non-admin member → role error; non-member → the group is invisible.
        createBasketballSeries(member, "InsufficientGroupRoleError");
        createBasketballSeries(stranger, "GroupNotFoundError");

        admin.document("""
                        mutation {
                          addGameSeriesSkipDate(input: { seriesId: %s, date: "%s" }) { __typename }
                        }
                        """.formatted(seriesId, today.plusWeeks(1)))
                .execute()
                .path("addGameSeriesSkipDate.__typename")
                .entity(String.class)
                .isEqualTo("AddGameSeriesSkipDateResponse");

        // Members read occurrences: anchored two weeks back, weekly → 4 dates in [today-14, today+7].
        String occurrencesQuery = """
                query {
                  group(idOrSlug: "%s") {
                    gameSeries(first: 10) {
                      edges { node { id upcomingOccurrences(from: "%s", to: "%s") {
                        localOccurrenceDate isSkipped startInstant
                      } } }
                    }
                  }
                }
                """.formatted(groupId, today.minusWeeks(2), today.plusWeeks(1));
        List<String> dates = member.document(occurrencesQuery)
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[*].localOccurrenceDate")
                .entityList(String.class)
                .get();
        assertThat(dates)
                .containsExactly(
                        today.minusWeeks(2).toString(),
                        today.minusWeeks(1).toString(),
                        today.toString(),
                        today.plusWeeks(1).toString());
        member.document(occurrencesQuery)
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[3].isSkipped")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[2].startInstant")
                .entity(String.class)
                .isEqualTo(ZonedDateTime.of(today, LocalTime.of(18, 0), NEW_YORK)
                        .toInstant()
                        .toString());

        // Member cannot mutate the series.
        member.document("""
                        mutation { endGameSeries(seriesId: %s) { __typename } }
                        """.formatted(seriesId))
                .execute()
                .path("endGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError");
    }

    @Test
    void memberMaterializes_idempotently_andGroupMembersButNotStrangersCanReadTheGame() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        String gameId = materialize(member, seriesId, today, true);
        assertThat(materialize(member, seriesId, today, false)).isEqualTo(gameId);

        // A member who neither materialized nor participates reads the PRIVATE game directly
        // (game.yaml group_member), with the casual-group context fields.
        otherMember
                .document("""
                        query {
                          game(id: %s) {
                            id visibility
                            group { id }
                            sourceSeries { id locationName }
                            sourceOccurrence { localOccurrenceDate materializedGame { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.visibility")
                .entity(String.class)
                .isEqualTo("PRIVATE")
                .path("game.group.id")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("game.sourceSeries.locationName")
                .entity(String.class)
                .isEqualTo("Rec Center")
                .path("game.sourceOccurrence.localOccurrenceDate")
                .entity(String.class)
                .isEqualTo(today.toString())
                .path("game.sourceOccurrence.materializedGame.id")
                .entity(String.class)
                .isEqualTo(gameId);

        // Group.games lists it for members.
        otherMember
                .document("""
                        query { group(idOrSlug: "%s") { games(first: 10) { edges { node { id } } } } }
                        """.formatted(groupId))
                .execute()
                .path("group.games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(gameId);

        // Game search (SQL query-plan path) includes it for a member, not for a stranger.
        String search = """
                query { games(input: { sportType: BASKETBALL }, first: 10) { edges { node { id } } } }
                """;
        assertThat(otherMember
                        .document(search)
                        .execute()
                        .path("games.edges[*].node.id")
                        .entityList(String.class)
                        .get())
                .contains(gameId);
        assertThat(stranger.document(search)
                        .execute()
                        .path("games.edges[*].node.id")
                        .entityList(String.class)
                        .get())
                .doesNotContain(gameId);

        // A stranger cannot read the game, and cannot materialize (series reads as not found).
        stranger.document("""
                        query { game(id: %s) { id } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> true)
                .verify();
        stranger.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("GameSeriesNotFoundError");
    }

    @Test
    void groupAdminWhoDidNotMaterialize_buildsTeamsWithAMemberAndAGuest() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);

        // TEAM-format series materialize participant-less; the admin (not the owner) forms teams.
        String teamInstanceId = admin.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Shirts" } }) {
                            __typename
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
                        """.formatted(teamInstanceId, otherMemberId))
                .execute()
                .path("addUserToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddUserToTeamInstanceResponse");

        admin.document("""
                        mutation {
                          addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: "Dave" }) {
                            __typename
                          }
                        }
                        """.formatted(teamInstanceId))
                .execute()
                .path("addGuestToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddGuestToTeamInstanceResponse");

        otherMember
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { ... on TeamInstance {
                              name roster { id } guests { displayName addedBy { id } }
                            } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.roster[0].id")
                .entity(String.class)
                .isEqualTo(otherMemberId.toString())
                .path("game.participants.edges[0].node.guests[0].displayName")
                .entity(String.class)
                .isEqualTo("Dave")
                .path("game.participants.edges[0].node.guests[0].addedBy.id")
                .entity(String.class)
                .isEqualTo(getCurrentUserId(admin).toString());

        // A plain member who isn't the owner cannot build teams.
        otherMember
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Skins" } }) {
                            __typename
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> true)
                .verify();
    }

    @Test
    void groupAdminWhoDidNotMaterialize_addsAndRemovesPlayersOnASinglesGame() {
        String dtstart = ZonedDateTime.of(today.minusWeeks(2), LocalTime.of(18, 0), NEW_YORK)
                .toInstant()
                .toString();
        String seriesId = admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, rrule: "FREQ=WEEKLY", dtstart: "%s", durationMinutes: 60,
                            sportType: TENNIS, gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                          }) { ... on CreateGameSeriesResponse { series { id } } }
                        }
                        """.formatted(groupId, dtstart))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String gameId = materialize(member, seriesId, today, true);

        String participantId = admin.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %d } }) {
                            __typename
                            ... on AddGameParticipantResponse { participant { ... on IndividualParticipant { id } } }
                          }
                        }
                        """.formatted(gameId, otherMemberId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();

        admin.document("""
                        mutation {
                          removeGameParticipant(input: { individual: { id: %s } }) { __typename }
                        }
                        """.formatted(participantId))
                .execute()
                .path("removeGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGameParticipantResponse");
    }

    @Test
    void groupAdminWhoDidNotMaterialize_renamesAndDeletesTeams() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);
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
                          updateGameParticipant(input: { teamInstance: { id: %s, name: "Skins" } }) {
                            ... on UpdateGameParticipantResponse { participant { ... on TeamInstance { name } } }
                          }
                        }
                        """.formatted(teamInstanceId))
                .execute()
                .path("updateGameParticipant.participant.name")
                .entity(String.class)
                .isEqualTo("Skins");

        admin.document("""
                        mutation {
                          removeGameParticipant(input: { teamInstance: { id: %s } }) { __typename }
                        }
                        """.formatted(teamInstanceId))
                .execute()
                .path("removeGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGameParticipantResponse");
    }

    @Test
    void groupAdminWhoDidNotMaterialize_removesTeamsInBatch() {
        // The batch path checks every team in one Cerbos call; game_group_admin matches only if
        // that call carries the principal's groupAdminIds attribute.
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);
        List<String> teamInstanceIds = List.of("Shirts", "Skins").stream()
                .map(name -> admin.document("""
                                mutation {
                                  addGameParticipant(input: { teamInstance: { gameId: %s, name: "%s" } }) {
                                    ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                                  }
                                }
                                """.formatted(gameId, name))
                        .execute()
                        .path("addGameParticipant.participant.id")
                        .entity(String.class)
                        .get())
                .toList();

        admin.document("""
                        mutation {
                          removeGameParticipants(input: { teamInstances: { ids: [%s] } }) {
                            ... on RemoveGameParticipantsResponse { ids }
                          }
                        }
                        """.formatted(String.join(", ", teamInstanceIds)))
                .execute()
                .path("removeGameParticipants.ids")
                .entityList(String.class)
                .containsExactly(teamInstanceIds.toArray(String[]::new));
    }

    @Test
    void groupMemberWhoIsNotAParticipant_seesStatsOfTheGroupGame() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);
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
        // The admin is neither owner nor participant: resolving the team's sport-specific metadata
        // goes through GameService.getGames(ids) — the JPA query-plan path — for a group admin.
        admin.document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) {
                            ... on AddUserToTeamInstanceResponse { teamInstance { metadata { __typename } } }
                          }
                        }
                        """.formatted(teamInstanceId, otherMemberId))
                .execute()
                .path("addUserToTeamInstance.teamInstance.metadata.__typename")
                .entity(String.class)
                .isEqualTo("BasketballParticipantMetadata");
        member.document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
        member.document("""
                        mutation {
                          saveBasketballStats(input: { userId: %d, gameId: %s, assists: 7 }) { __typename }
                        }
                        """.formatted(otherMemberId, gameId))
                .execute()
                .path("saveBasketballStats.__typename")
                .entity(String.class)
                .isEqualTo("SaveBasketballStatsResponse");

        String statsQuery = """
                query { basketballStats(input: { gameIds: [%s] }, first: 10) { edges { node { assists } } } }
                """.formatted(gameId);
        admin.document(statsQuery)
                .execute()
                .path("basketballStats.edges[0].node.assists")
                .entity(Integer.class)
                .isEqualTo(7);
        stranger.document(statsQuery)
                .execute()
                .path("basketballStats.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void archivingTheGroup_endsItsSeries_andFreezesSeriesWrites() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        admin.document("""
                        mutation { archiveGroup(groupId: %s) { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");

        admin.document("""
                        query { group(idOrSlug: "%s") { gameSeries(first: 10) { edges { node { status } } } } }
                        """.formatted(groupId))
                .execute()
                .path("group.gameSeries.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("ENDED");

        materializeExpecting(member, seriesId, "GameSeriesEndedError");
        createBasketballSeries(admin, "GroupArchivedError");
        admin.document("""
                        mutation {
                          updateGameSeries(input: { seriesId: %s, name: "Renamed" }) { __typename }
                        }
                        """.formatted(seriesId))
                .execute()
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError");
    }

    private void materializeExpecting(HttpGraphQlTester tester, String seriesId, String expectedTypename) {
        tester.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }
}
