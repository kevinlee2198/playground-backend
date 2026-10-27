package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.statistic.service.BasketballStatsService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * League and group admins enter per-player stats with owner/editor-equivalent rights (any player, any
 * stat-entry mode, after FINALIZED) while {@code delete} stays owner-only. Runs through real Cerbos and the
 * real batch permission path.
 */
class AdminStatEntryIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    private BasketballStatsService basketballStatsService;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester player;
    private HttpGraphQlTester otherPlayer;
    private HttpGraphQlTester plainMember;
    private Long playerId;
    private Long otherPlayerId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;

    @BeforeEach
    void setUpLeague() {
        owner = provisionedTester("ase-owner");
        orgAdmin = provisionedTester("ase-org-admin");
        player = provisionedTester("ase-player");
        otherPlayer = provisionedTester("ase-other-player");
        plainMember = provisionedTester("ase-plain-member");
        playerId = getCurrentUserId(player);
        otherPlayerId = getCurrentUserId(otherPlayer);

        fixtures = new LeagueTestFixtures(owner);
        String orgId = fixtures.createOrganization("Stat Org");
        leagueId = fixtures.createLeague(orgId, "Stat League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, player, playerId);
        fixtures.addMember(leagueId, otherPlayer, otherPlayerId);
        fixtures.addMember(leagueId, plainMember, getCurrentUserId(plainMember));
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, playerId), null);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, otherPlayerId), null);
    }

    @Test
    void leagueAdmin_createsAndUpdatesPlayerStat_onFinalizedLeagueGame() {
        String gameId = startedLeagueGame();
        saveAssists(owner, playerId, gameId, 3)
                .path("saveBasketballStats.basketballStats.assists")
                .hasValue();
        endAndFinalize(owner, gameId);

        // update an existing stat, and create one for a second player, both after FINALIZED
        saveAssists(orgAdmin, playerId, gameId, 9)
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(9);
        saveAssists(orgAdmin, otherPlayerId, gameId, 4)
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(4);
    }

    @Test
    void leagueAdmin_selfReportGame_createsStatForOtherPlayer() {
        String gameId = startedLeagueGame();
        owner.document("""
                        mutation { updateGame(input: { id: %s, statEntryMode: SELF_REPORT }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameResponse");

        // a participant may only write their own stats in SELF_REPORT; the league admin may write anyone's
        saveAssists(player, otherPlayerId, gameId, 5)
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
        saveAssists(orgAdmin, otherPlayerId, gameId, 5)
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(5);
    }

    @Test
    void plainLeagueMember_denied() {
        String gameId = startedLeagueGame();

        saveAssists(plainMember, playerId, gameId, 2)
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void leagueAdmin_cannotDeleteStats() {
        String gameId = startedLeagueGame();
        saveAssists(owner, playerId, gameId, 3)
                .path("saveBasketballStats.basketballStats.id")
                .hasValue();

        assertThatThrownBy(() -> basketballStatsService.deleteStats(
                        Set.of(Long.valueOf(gameId)), Set.of(), principalOf(orgAdmin)))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(basketballStatsService
                        .deleteStats(Set.of(Long.valueOf(gameId)), Set.of(), principalOf(owner))
                        .size())
                .isEqualTo(1);
    }

    @Test
    void groupAdmin_createsAndUpdatesPlayerStat_onFinalizedGroupGame() {
        GroupGame group = startedGroupGame();
        endAndFinalize(group.owner(), group.gameId());

        saveAssists(group.groupAdmin(), group.ownerId(), group.gameId(), 6)
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(6);
        saveAssists(group.groupAdmin(), group.ownerId(), group.gameId(), 8)
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(8);
    }

    @Test
    void groupAdmin_batchDelete_denied_ownerBatchDelete_allowed() {
        GroupGame group = startedGroupGame();
        saveAssists(group.owner(), group.ownerId(), group.gameId(), 2)
                .path("saveBasketballStats.basketballStats.id")
                .hasValue();
        Set<Long> gameIds = Set.of(Long.valueOf(group.gameId()));

        assertThatThrownBy(() -> basketballStatsService.deleteStats(gameIds, Set.of(), principalOf(group.groupAdmin())))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(basketballStatsService
                        .deleteStats(gameIds, Set.of(), principalOf(group.owner()))
                        .size())
                .isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private record GroupGame(HttpGraphQlTester owner, Long ownerId, HttpGraphQlTester groupAdmin, String gameId) {}

    private String startedLeagueGame() {
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        startGame(owner, gameId);
        return gameId;
    }

    /** A casual-group game materialized (and so owned) by a plain member who plays in it; a second member is promoted to group admin. */
    private GroupGame startedGroupGame() {
        HttpGraphQlTester groupOwner = provisionedTester("ase-group-owner");
        HttpGraphQlTester groupAdmin = provisionedTester("ase-group-admin");
        Long groupOwnerId = getCurrentUserId(groupOwner);
        Long groupAdminId = getCurrentUserId(groupAdmin);
        HttpGraphQlTester creator = provisionedTester("ase-group-creator");

        String groupId = creator.document("""
                        mutation {
                          createGroup(input: { name: "Stat Hoops", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        for (Long userId : new Long[] {groupOwnerId, groupAdminId}) {
            creator.document("""
                            mutation {
                              addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                            }
                            """.formatted(groupId, userId))
                    .execute()
                    .path("addGroupMember.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGroupMemberResponse");
        }
        creator.document("""
                        mutation {
                          promoteToGroupAdmin(input: { groupId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, groupAdminId))
                .execute()
                .path("promoteToGroupAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToGroupAdminResponse");

        LocalDate today = LocalDate.now(NEW_YORK);
        String dtstart = ZonedDateTime.of(today.minusWeeks(2), LocalTime.of(18, 0), NEW_YORK)
                .toInstant()
                .toString();
        String seriesId = creator.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Run", rrule: "FREQ=WEEKLY", dtstart: "%s",
                            durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) { ... on CreateGameSeriesResponse { series { id } } }
                        }
                        """.formatted(groupId, dtstart))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String gameId = groupOwner
                .document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();

        String teamInstanceId = groupOwner
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team A" }}) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        groupOwner
                .document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) {
                            ... on AddUserToTeamInstanceResponse { teamInstance { id } }
                          }
                        }
                        """.formatted(teamInstanceId, groupOwnerId))
                .execute()
                .path("addUserToTeamInstance.teamInstance.id")
                .hasValue();
        startGame(groupOwner, gameId);
        return new GroupGame(groupOwner, groupOwnerId, groupAdmin, gameId);
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { startGame(input: { id: %s }) { ... on StartGameResponse { game { id } } } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    private void endAndFinalize(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { endGame(input: { id: %s }) { ... on EndGameResponse { game { id } } } }
                        """.formatted(gameId)).execute().path("endGame.game.id").hasValue();
        tester.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    private GraphQlTester.Response saveAssists(HttpGraphQlTester tester, Long userId, String gameId, int assists) {
        return tester.document("""
                        mutation { saveBasketballStats(input: { userId: %d, gameId: %s, assists: %d }) {
                          ... on SaveBasketballStatsResponse { basketballStats { id assists } }
                        } }
                        """.formatted(userId, gameId, assists)).execute();
    }

    private PlaygroundPrincipal principalOf(HttpGraphQlTester tester) {
        Long id = getCurrentUserId(tester);
        return new PlaygroundPrincipal(
                id,
                "ase-" + id,
                "ase-" + id + "@example.com",
                "Ase",
                "User",
                "Ase User " + id,
                Set.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + "USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
