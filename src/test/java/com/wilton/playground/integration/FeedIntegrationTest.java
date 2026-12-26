package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class FeedIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String START = "2026-04-01T18:00:00Z";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private void addIndividualParticipant(HttpGraphQlTester tester, String gameId, String userId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, userId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant")
                .hasValue();
    }

    @Nested
    class FollowingActivityFeed {

        private static final String USER1_ID = "feed-user1";
        private static final String USER2_ID = "feed-user2";
        private static final String USER3_ID = "feed-user3";

        @Test
        void showsFollowedUserGames() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);
            Long user2InternalId = getCurrentUserId(user2);

            followUser(user1, user2InternalId);

            String userId = getCurrentUserId(user2).toString();
            String gameId = createTennisSinglesGameAndGetId(user2);
            addIndividualParticipant(user2, gameId, userId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges {
                                  node {
                                    id
                                    sportType
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void excludesNonFollowedUserGames() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ex");
            HttpGraphQlTester user3 = authenticatedTester(USER3_ID + "-ex");
            provisionUser(user3);

            String userId = getCurrentUserId(user3).toString();
            String gameId = createTennisSinglesGameAndGetId(user3);
            addIndividualParticipant(user3, gameId, userId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges {
                                  node {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class HistoryAndBlocks {

        @Test
        void followedUserWithHistoryOff_contributesNothing() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            followUser(viewer.tester(), followed.id());
            String singlesGameId = tennisGameAt(followed, START, followed);
            String teamGameId = basketballGameWith(followed, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(singlesGameId, teamGameId);

            setShowGameHistory(followed, false);

            assertThat(feedIds(viewer)).isEmpty();
        }

        @Test
        void followedUserWithHistoryOff_gameStillComesThroughAnotherFollowedPlayer() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account followed2 = account("feed-followed2");
            followUser(viewer.tester(), followed.id());
            followUser(viewer.tester(), followed2.id());
            String sharedGameId = tennisGameAt(followed, START, followed, followed2);
            String soloGameId = tennisGameAt(followed, START, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(sharedGameId, soloGameId);

            setShowGameHistory(followed, false);

            assertThat(feedIds(viewer)).containsExactly(sharedGameId);
        }

        @Test
        void viewersOwnGames_appear_evenWithTheViewersHistoryOff() {
            Account viewer = account("feed-viewer");
            String gameId = tennisGameAt(viewer, START, viewer);

            setShowGameHistory(viewer, false);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void privateTeamGameOfAFollowedUser_absent_untilTheViewerIsInvited() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String gameId = basketballGame(owner, START, "PRIVATE", followed);
            assertThat(feedIds(viewer)).isEmpty();

            invite(owner, gameId, viewer);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void privateGame_presentOnlyThroughAnAcceptedInvitation() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String gameId = basketballGame(owner, START, "PRIVATE", followed);
            assertThat(feedIds(viewer)).isEmpty();

            accept(viewer, invite(owner, gameId, viewer));

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void privateGame_absentOnceTheInvitationIsCancelled() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String gameId = basketballGame(owner, START, "PRIVATE", followed);
            String invitationId = invite(owner, gameId, viewer);
            assertThat(feedIds(viewer)).containsExactly(gameId);

            cancel(owner, invitationId);

            assertThat(feedIds(viewer)).isEmpty();
        }

        @Test
        void privateGame_presentOnlyThroughGameMembership() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String gameId = basketballGame(owner, START, "PRIVATE", followed);
            assertThat(feedIds(viewer)).isEmpty();

            addEditor(owner, gameId, viewer);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void privateGame_presentWhenTheViewerPlaysInIt() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String singlesGameId = tennisGame(owner, START, "PRIVATE", viewer);
            String teamGameId = basketballGame(owner, START, "PRIVATE", viewer);
            String followedsGameId = basketballGame(owner, START, "PRIVATE", followed);

            List<String> feed = feedIds(viewer);

            assertThat(feed).containsExactlyInAnyOrder(singlesGameId, teamGameId);
            assertThat(feed).doesNotContain(followedsGameId);
        }

        @Test
        void followedUserWithoutPreferencesRow_gamesStillInFeed() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            followUser(viewer.tester(), followed.id());
            String gameId = tennisGameAt(followed, START, followed);

            deletePreferencesRow(followed);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void viewerBlocksOwner_gameAbsent_evenThoughAFollowedUserPlays() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String ownersGameId = tennisGameAt(owner, START, followed);
            String followedsGameId = tennisGameAt(followed, START, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(ownersGameId, followedsGameId);

            block(viewer, owner);

            assertThat(feedIds(viewer)).containsExactly(followedsGameId);
        }

        @Test
        void ownerBlocksViewer_gameAbsent_evenThoughAFollowedUserPlays() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String ownersGameId = tennisGameAt(owner, START, followed);
            String followedsGameId = tennisGameAt(followed, START, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(ownersGameId, followedsGameId);

            block(owner, viewer);

            assertThat(feedIds(viewer)).containsExactly(followedsGameId);
        }

        @Test
        void viewerBlocksOwner_onlyTheGamesTheViewerPlaysInStay_andPagesAreFull() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String singlesGameId = tennisGame(owner, "2026-04-06T18:00:00Z", "PRIVATE", viewer);
            tennisGameAt(owner, "2026-04-05T18:00:00Z", followed);
            basketballGame(owner, "2026-04-04T18:00:00Z", "PUBLIC", followed);
            String teamGameId = basketballGame(owner, "2026-04-03T18:00:00Z", "PRIVATE", viewer, followed);
            String followedsGameId = tennisGameAt(followed, "2026-04-02T18:00:00Z", followed);
            assertThat(feedIds(viewer)).hasSize(5);

            block(viewer, owner);

            assertThat(feedIds(viewer)).containsExactly(singlesGameId, teamGameId, followedsGameId);
            assertThat(feedIds(viewer, 2, null)).containsExactly(singlesGameId, teamGameId);
            assertThat(feedIds(viewer, 2, feedEndCursor(viewer, 2, null))).containsExactly(followedsGameId);
        }

        @Test
        void ownerBlocksViewer_theGameTheViewerPlaysInStays() {
            Account viewer = account("feed-viewer");
            Account owner = account("feed-owner");
            String gameId = tennisGameAt(owner, START, viewer);

            block(owner, viewer);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void viewerEditsButDoesNotPlayInABlockedOwnersGame_gameAbsent() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String gameId = tennisGameAt(owner, START, followed);
            addEditor(owner, gameId, viewer);
            assertThat(feedIds(viewer)).containsExactly(gameId);

            block(viewer, owner);

            assertThat(feedIds(viewer)).isEmpty();
        }

        @Test
        void viewerIsInvitedButDoesNotPlayInABlockedOwnersGame_gameAbsent() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String pendingGameId = tennisGameAt(owner, START, followed);
            invite(owner, pendingGameId, viewer);
            String acceptedGameId = tennisGameAt(owner, START, followed);
            accept(viewer, invite(owner, acceptedGameId, viewer));
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(pendingGameId, acceptedGameId);

            block(viewer, owner);

            assertThat(feedIds(viewer)).isEmpty();
        }

        @Test
        void viewerBlocksThePersonTheyFollow_onlyTheGamesTheyPlayedTogetherStay() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            followUser(viewer.tester(), followed.id());
            String followedsGameTogether = tennisGameAt(followed, START, followed, viewer);
            String ownersGameTogether = tennisGameAt(owner, START, followed, viewer);
            String followedsGameAlone = tennisGameAt(followed, START, followed);
            String ownersGameWithoutTheViewer = tennisGameAt(owner, START, followed);
            assertThat(feedIds(viewer))
                    .containsExactlyInAnyOrder(
                            followedsGameTogether, ownersGameTogether, followedsGameAlone, ownersGameWithoutTheViewer);

            block(viewer, followed);

            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(followedsGameTogether, ownersGameTogether);
        }

        @Test
        void blockedNonOwnerParticipant_doesNotHideTheGame() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            Account blocked = account("feed-blocked");
            followUser(viewer.tester(), followed.id());
            String ownersGameId = tennisGameAt(owner, START, followed, blocked);
            String blockedsGameId = tennisGameAt(blocked, START, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(ownersGameId, blockedsGameId);

            block(viewer, blocked);

            assertThat(feedIds(viewer)).containsExactly(ownersGameId);
        }

        @Test
        void blockedEditor_doesNotHideTheGame() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account owner = account("feed-owner");
            Account blocked = account("feed-blocked");
            followUser(viewer.tester(), followed.id());
            String ownersGameId = tennisGameAt(owner, START, followed);
            addEditor(owner, ownersGameId, blocked);
            String blockedsGameId = tennisGameAt(blocked, START, followed);
            assertThat(feedIds(viewer)).containsExactlyInAnyOrder(ownersGameId, blockedsGameId);

            block(viewer, blocked);

            assertThat(feedIds(viewer)).containsExactly(ownersGameId);
        }

        @Test
        void blocksButNothingToShow_returnsEmpty() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            followUser(viewer.tester(), followed.id());
            String gameId = tennisGameAt(followed, START, followed);
            assertThat(feedIds(viewer)).containsExactly(gameId);

            block(viewer, followed);

            assertThat(feedIds(viewer)).isEmpty();
        }

        @Test
        void gamesOfSomeoneOnlyAnotherAccountFollows_notInFeed() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account other = account("feed-other");
            Account stranger = account("feed-stranger");
            followUser(viewer.tester(), followed.id());
            followUser(other.tester(), stranger.id());
            String followedsGameId = tennisGameAt(followed, START, followed);
            tennisGameAt(stranger, START, stranger);

            assertThat(feedIds(viewer)).containsExactly(followedsGameId);
        }

        @Test
        void severalFollowedUsersOnOneGame_appearsOnce() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            Account followed2 = account("feed-followed2");
            followUser(viewer.tester(), followed.id());
            followUser(viewer.tester(), followed2.id());
            String gameId = basketballGameWith(followed, followed, followed2, viewer);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void pagination_walksEveryGameOnce_inOrder() {
            Account viewer = account("feed-viewer");
            Account followed = account("feed-followed");
            followUser(viewer.tester(), followed.id());
            String april5 = basketballGame(followed, "2026-04-05T18:00:00Z", "PUBLIC", followed);
            String april4Created1st = basketballGame(followed, "2026-04-04T18:00:00Z", "PUBLIC", followed);
            String april4Created2nd = basketballGame(followed, "2026-04-04T18:00:00Z", "PUBLIC", followed);
            String april2 = basketballGame(followed, "2026-04-02T18:00:00Z", "PUBLIC", followed);
            String april3 = tennisGameAt(followed, "2026-04-03T18:00:00Z", followed);

            List<String> walked = new ArrayList<>();
            String after = null;
            List<String> page = feedIds(viewer, 2, after);
            while (!page.isEmpty() && walked.size() < 10) {
                walked.addAll(page);
                after = feedEndCursor(viewer, 2, after);
                page = feedIds(viewer, 2, after);
            }

            assertThat(walked).containsExactly(april5, april4Created2nd, april4Created1st, april3, april2);
        }
    }

    @Nested
    class RecordedGames {

        @Test
        void gameRecordedByABlockedUser_ownedBySomeoneElse_staysOnlyForAViewerWhoPlaysInIt() {
            Account recorder = account("feed-recorder");
            Account player = account("feed-player");
            Account follower = account("feed-follower");
            Account newOwner = account("feed-new-owner");
            followUser(follower.tester(), player.id());
            String gameId = loggedGameTheViewerPlaysIn(recorder, player);
            addEditor(recorder, gameId, follower);
            transferOwnership(recorder, gameId, newOwner);
            assertThat(feedIds(player)).containsExactly(gameId);
            assertThat(feedIds(follower)).containsExactly(gameId);

            block(player, recorder);
            block(follower, recorder);

            assertThat(feedIds(player)).containsExactly(gameId);
            assertThat(feedIds(follower)).isEmpty();
        }

        @Test
        void loggedGameTheViewerPlaysIn_noBlock_present() {
            Account recorder = account("feed-recorder");
            Account viewer = account("feed-viewer");
            Account stranger = account("feed-stranger");
            String gameId = loggedGameTheViewerPlaysIn(recorder, viewer);

            block(viewer, stranger);

            assertThat(feedIds(viewer)).containsExactly(gameId);
        }
    }

    @Nested
    class ViewerFollowingUsers {

        @Test
        void followedPlayerWithATeamGame_isListedOnTheirSinglesGame() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            followUser(viewer.tester(), followed.id());
            basketballGameWith(followed, followed);
            String singlesGameId = tennisGameAt(followed, START, followed);

            assertThat(followingUserIds(viewer.tester(), singlesGameId)).containsExactly(followed.id());
        }

        @Test
        void followedPlayerWithTwoSinglesGames_isListedOnceOnTheirTeamGame() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            followUser(viewer.tester(), followed.id());
            String teamGameId = basketballGameWith(followed, followed);
            tennisGameAt(followed, START, followed);
            tennisGameAt(followed, START, followed);

            assertThat(followingUserIds(viewer.tester(), teamGameId)).containsExactly(followed.id());
        }

        @Test
        void followedPlayerWithHistoryOff_isNotListed_onAGameThatAppearsThroughAnother() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            Account followed2 = account("vfu-followed2");
            followUser(viewer.tester(), followed.id());
            followUser(viewer.tester(), followed2.id());
            String gameId = tennisGameAt(followed, START, followed, followed2);

            setShowGameHistory(followed, false);

            assertThat(followingUserIds(viewer.tester(), gameId)).containsExactly(followed2.id());
            assertThat(feedIds(viewer)).containsExactly(gameId);
        }

        @Test
        void followedUserWithoutPreferencesRow_isListed() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            followUser(viewer.tester(), followed.id());
            String gameId = tennisGameAt(followed, START, followed);

            deletePreferencesRow(followed);

            assertThat(followingUserIds(viewer.tester(), gameId)).containsExactly(followed.id());
        }

        @Test
        void notFollowed_isNotListed() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            Account stranger = account("vfu-stranger");
            Account other = account("vfu-other");
            followUser(viewer.tester(), followed.id());
            followUser(other.tester(), stranger.id());
            String gameId = tennisGameAt(stranger, START, followed, stranger);

            assertThat(followingUserIds(viewer.tester(), gameId)).containsExactly(followed.id());
        }

        @Test
        void capsAtTen_ascendingByUserId() {
            Account viewer = account("vfu-viewer");
            List<Account> team = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                Account player = account("vfu-player" + i);
                followUser(viewer.tester(), player.id());
                team.add(player);
            }
            String gameId = basketballGameWith(team.getFirst(), team.toArray(Account[]::new));

            List<Long> expected =
                    team.stream().map(Account::id).sorted().limit(10).toList();
            assertThat(followingUserIds(viewer.tester(), gameId)).containsExactlyElementsOf(expected);
        }

        @Test
        void anonymous_getsAnEmptyList() {
            Account owner = account("vfu-owner");
            String gameId = tennisGameAt(owner, START, owner);

            assertThat(followingUserIds(graphQlTester, gameId)).isEmpty();
        }

        @Test
        void followedPlayerOnBothTeams_isListedOnce() {
            Account viewer = account("vfu-viewer");
            Account followed = account("vfu-followed");
            followUser(viewer.tester(), followed.id());
            String gameId = basketballGameWith(followed, followed);
            addTeam(followed, gameId, "Other team");
            jdbcTemplate.update("""
                    INSERT INTO team_instance_members (team_instance_id, user_id)
                    SELECT id, ? FROM team_instance WHERE game_id = ? AND name = 'Other team'
                    """, followed.id(), Long.valueOf(gameId));

            assertThat(followingUserIds(viewer.tester(), gameId)).containsExactly(followed.id());
        }

        @Test
        void eachGameInABatch_getsItsOwnCappedList() {
            Account viewer = account("vfu-viewer");
            List<Account> team = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                Account player = account("vfu-player" + i);
                followUser(viewer.tester(), player.id());
                team.add(player);
            }
            Account followed = account("vfu-followed");
            followUser(viewer.tester(), followed.id());
            String teamGameId = basketballGameWith(team.getFirst(), team.toArray(Account[]::new));
            String singlesGameId = tennisGameAt(followed, START, followed);

            GraphQlTester.Response feed = viewer.tester().document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges { node { id viewerFollowingUsers { nodes { id } } } }
                              }
                            }
                            """).execute();
            feed.errors().verify();

            List<Long> lowestTen =
                    team.stream().map(Account::id).sorted().limit(10).toList();
            assertThat(followingUserIds(feed, teamGameId)).containsExactlyElementsOf(lowestTen);
            assertThat(followingUserIds(feed, singlesGameId)).containsExactly(followed.id());
        }

        @Test
        void viewerBlocksSomeoneTheyFollow_thatPersonIsNotInNodes() {
            Account viewer = account("vfu-viewer");
            Account owner = account("vfu-owner");
            Account blocked = account("vfu-blocked");
            Account kept = account("vfu-kept");
            followUser(viewer.tester(), blocked.id());
            followUser(viewer.tester(), kept.id());
            String gameId = tennisGameAt(owner, START, blocked, kept);
            List<Long> both = Stream.of(blocked.id(), kept.id()).sorted().toList();
            assertThat(followingUserIds(viewer.tester(), gameId).equals(both))
                    .as("both followed players listed before the block")
                    .isTrue();

            block(viewer, blocked);

            assertThat(followingUserIds(viewer.tester(), gameId).equals(List.of(kept.id())))
                    .as("only the player not in a block with the viewer listed")
                    .isTrue();
        }
    }

    private static String tennisGameAt(Account owner, String startIso, Account... players) {
        return tennisGame(owner, startIso, "PUBLIC", players);
    }

    private static String tennisGame(Account owner, String startIso, String visibility, Account... players) {
        String gameId = createGame(owner, """
                tennis: { requestId: "%s", startDate: "%s", metadata: { format: SINGLES }, visibility: %s }
                """.formatted(UUID.randomUUID(), startIso, visibility));
        for (Account player : players) {
            assertThat(mutationTypename(
                            owner,
                            "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                                    .formatted(gameId, player.id())))
                    .isEqualTo("AddGameParticipantResponse");
        }
        return gameId;
    }

    private static String basketballGameWith(Account owner, Account... teamMembers) {
        return basketballGame(owner, START, "PUBLIC", teamMembers);
    }

    private static String basketballGame(Account owner, String startIso, String visibility, Account... teamMembers) {
        String gameId = createGame(owner, """
                basketball: { requestId: "%s", startDate: "%s", metadata: { format: FIVE_ON_FIVE }, visibility: %s }
                """.formatted(UUID.randomUUID(), startIso, visibility));
        addTeam(owner, gameId, "Team", teamMembers);
        return gameId;
    }

    private static void addTeam(Account owner, String gameId, String name, Account... members) {
        owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s", gameId: %s, name: "%s", userIds: [%s]
                          } }) {
                            __typename
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId, name, userIds(members)))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
    }

    private static String createGame(Account owner, String sportInput) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { %s }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(sportInput))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static String userIds(Account... accounts) {
        return Arrays.stream(accounts).map(account -> account.id().toString()).collect(Collectors.joining(", "));
    }

    private static String invite(Account owner, String gameId, Account invitee) {
        return owner.tester()
                .document("""
                        mutation {
                          sendGameInvitations(input: { gameId: %s, userIds: [%d] }) {
                            ... on SendGameInvitationsResponse { invitations { id } }
                          }
                        }
                        """.formatted(gameId, invitee.id()))
                .execute()
                .path("sendGameInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private static void accept(Account invitee, String invitationId) {
        invitee.tester()
                .document("""
                        mutation {
                          acceptGameInvitation(input: { invitationId: %s }) {
                            ... on AcceptGameInvitationResponse { invitation { status } }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    private static void cancel(Account owner, String invitationId) {
        owner.tester()
                .document("""
                        mutation {
                          cancelGameInvitation(input: { invitationId: %s }) {
                            ... on CancelGameInvitationResponse { invitation { status } }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("cancelGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    private static void addEditor(Account owner, String gameId, Account editor) {
        owner.tester()
                .document("mutation { addGameEditor(input: { gameId: %s, userId: %d }) { __typename } }"
                        .formatted(gameId, editor.id()))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");
    }

    private String loggedGameTheViewerPlaysIn(Account recorder, Account viewer) {
        String gameId = logBasketball(recorder, named("A", me()), named("B", guest("Bo")), false);
        addEditor(recorder, gameId, viewer);
        viewer.tester()
                .document("mutation { addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename } }"
                        .formatted(teamId(recorder, gameId, "B"), viewer.id()))
                .execute()
                .path("addUserToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddUserToTeamInstanceResponse");
        return gameId;
    }

    private static String teamId(Account caller, String gameId, String name) {
        return caller.tester()
                .document(
                        "query { game(id: %s) { participants(first: 10) { edges { node { ... on TeamInstance { id name } } } } } }"
                                .formatted(gameId))
                .execute()
                .path("game.participants.edges[?(@.node.name == '%s')].node.id".formatted(name))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private static void transferOwnership(Account owner, String gameId, Account newOwner) {
        owner.tester()
                .document("mutation { transferGameOwnership(input: { gameId: %s, userId: %d }) { __typename } }"
                        .formatted(gameId, newOwner.id()))
                .execute()
                .path("transferGameOwnership.__typename")
                .entity(String.class)
                .isEqualTo("TransferGameOwnershipResponse");
    }

    private static void setShowGameHistory(Account account, boolean showGameHistory) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { showGameHistory: %s }) {
                            ... on UpdateUserPreferencesResponse { preferences { showGameHistory } }
                          }
                        }
                        """.formatted(showGameHistory))
                .execute()
                .path("updateUserPreferences.preferences.showGameHistory")
                .entity(Boolean.class)
                .isEqualTo(showGameHistory);
    }

    private void deletePreferencesRow(Account account) {
        assertThat(jdbcTemplate.update("DELETE FROM user_preferences WHERE user_id = ?", account.id()))
                .isEqualTo(1);
    }

    private static List<String> feedIds(Account viewer) {
        return feedIds(viewer, 10, null);
    }

    private static List<String> feedIds(Account viewer, int first, String after) {
        return feedPage(viewer, first, after)
                .path("followingActivityFeed.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static String feedEndCursor(Account viewer, int first, String after) {
        return feedPage(viewer, first, after)
                .path("followingActivityFeed.pageInfo.endCursor")
                .entity(String.class)
                .get();
    }

    private static List<Long> followingUserIds(GraphQlTester tester, String gameId) {
        GraphQlTester.Response response = tester.document(
                        "query { game(id: %s) { viewerFollowingUsers { nodes { id } } } }".formatted(gameId))
                .execute();
        response.errors().verify();
        return response.path("game.viewerFollowingUsers.nodes[*].id")
                .entityList(Long.class)
                .get();
    }

    private static List<Long> followingUserIds(GraphQlTester.Response feed, String gameId) {
        return feed.path("followingActivityFeed.edges[?(@.node.id == '%s')].node.viewerFollowingUsers.nodes[*].id"
                        .formatted(gameId))
                .entityList(Long.class)
                .get();
    }

    private static GraphQlTester.Response feedPage(Account viewer, int first, String after) {
        String paging =
                after == null ? "first: %d".formatted(first) : "first: %d, after: \"%s\"".formatted(first, after);
        GraphQlTester.Response response =
                viewer.tester().document("""
                        query {
                          followingActivityFeed(%s) {
                            edges { node { id } }
                            pageInfo { endCursor }
                          }
                        }
                        """.formatted(paging)).execute();
        response.errors().verify();
        return response;
    }
}
