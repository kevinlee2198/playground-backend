package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.core.repository.GameRepository;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class AccountHoldersOnLoggedGamesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String ADDED = "AddUserToTeamInstanceResponse";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account owner;
    private Account friend;

    @BeforeEach
    void provisionAccounts() {
        owner = account("ahl-owner");
        friend = account("ahl-friend");
    }

    @Test
    void ownerAddsAFriendToTheirTeam_friendNotifiedOnce_tagWritten_loggerNotNotified() {
        String gameId = loggerOnTeam1();

        assertThat(mutationTypename(owner, addUserCall(teams(gameId).get("Hoopers"), friend)))
                .isEqualTo(ADDED);

        assertAddedAndNotified(gameId, owner);
        assertThat(noticeCount(gameId, friend)).isOne();
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void editorAddsAFriend_addedByIsTheEditor_taggedByTheEditor() {
        String gameId = loggerOnTeam1();
        Account editor = editor(gameId, "ahl-editor");

        assertThat(mutationTypename(editor, addUserCall(teams(gameId).get("Rivals"), friend)))
                .isEqualTo(ADDED);

        assertAddedAndNotified(gameId, editor);
        assertThat(taggedBy(gameId, owner)).isEmpty();
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void taggedFriend_canLeave_saveOwnStats_cannotJoinAnotherTeam_cannotBeReAdded() {
        String gameId = loggerOnTeam1();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, addUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo(ADDED);

        friend.tester()
                .document("query { game(id: %s) { gameStatus viewerCan { leave } } }".formatted(gameId))
                .execute()
                .path("game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE")
                .path("game.viewerCan.leave")
                .entity(Boolean.class)
                .isEqualTo(true);
        saveOwnStats(friend, "saveBasketballStats", gameId, "assists: 2");
        assertForbidden(friend, addUserCall(teams.get("Rivals"), friend));
        assertThat(mutationTypename(friend, removeUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(refusedIds(owner, addUserCall(teams.get("Hoopers"), friend), "PlayerLeftGameError"))
                .containsExactly(String.valueOf(friend.id()));
        assertThat(roster(teams.get("Hoopers"))).containsExactly(owner.id());
        assertThat(roster(teams.get("Rivals"))).isEmpty();
    }

    @Test
    void friendLeaves_tagGone_statsGone_nobodyNotified() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");
        assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);
        awaitNotificationCount(friend.tester(), 1);
        saveOwnStats(friend, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(friend, removeUserCall(hoopers, friend)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(taggedBy(gameId, friend)).isEmpty();
        assertThat(basketballStatsCount(gameId, friend)).isZero();
        assertThat(noticeCount(gameId, friend)).isOne();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");

        assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);
        awaitNotificationCount(friend.tester(), 1);
        for (int round = 0; round < 2; round++) {
            assertThat(mutationTypename(owner, removeUserCall(hoopers, friend)))
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");
            assertThat(taggedBy(gameId, friend)).isEmpty();
            assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);
        }

        assertThat(taggedBy(gameId, friend)).containsExactly(owner.id());
        assertThat(noticeCount(gameId, friend)).isOne();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
    }

    @Test
    void ownerReAddsAFriendAlreadyOnThatTeam_noErrorNoSecondTag() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");
        assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);

        assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);

        assertThat(roster(hoopers)).containsExactlyInAnyOrder(owner.id(), friend.id());
        assertThat(taggedBy(gameId, friend)).containsExactly(owner.id());
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
    }

    @Test
    void addUsers_overTheDoublesCap_sideSize_noTagNoNotification() {
        String gameId = loggedGameId(logGameRaw(
                owner,
                input(
                        "{ tennis: { format: DOUBLES } }",
                        yesterdayInChicago(),
                        side(owner, named("Aces", me(), guest("Ann")), null),
                        side(owner, named("Volleys", guest("Cy"), guest("Di")), null),
                        "")));
        String aces = teams(gameId).get("Aces");

        assertInvalidInput(
                owner,
                "addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] })".formatted(aces, friend.id()),
                "userIds",
                "SIDE_SIZE");

        assertThat(roster(aces)).containsExactly(owner.id());
        assertThat(countFor("game_tag", gameId)).isZero();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 0);
    }

    @Test
    void rosterBatch_movingAPlayerBetweenTeams_notifiesNobody_keepsTheirStats() {
        String gameId = loggerOnTeam1();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, addUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo(ADDED);
        awaitNotificationCount(friend.tester(), 1);
        saveOwnStats(friend, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(
                        owner,
                        "updateGameParticipants(input: { teamInstances: { teamInstances: ["
                                + "{ id: %s, userIds: [%s] }, { id: %s, userIds: [%s] }] } })"
                                        .formatted(teams.get("Hoopers"), owner.id(), teams.get("Rivals"), friend.id())))
                .isEqualTo("UpdateGameParticipantsResponse");

        assertThat(roster(teams.get("Hoopers"))).containsExactly(owner.id());
        assertThat(roster(teams.get("Rivals"))).containsExactly(friend.id());
        assertThat(basketballStatsCount(gameId, friend)).isOne();
        assertThat(taggedBy(gameId, friend)).containsExactly(owner.id());
        assertThat(countFor("game_self_removal", gameId)).isZero();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void batchAdd_blockedAndSelfRemoved_blockRefusalWins_nothingSaved() {
        Account blocker = account("ahl-blocker");
        block(blocker, owner);
        String gameId = loggerOnTeam1();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, addUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo(ADDED);
        assertThat(mutationTypename(friend, removeUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(refusedIds(
                        owner,
                        "addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s, %s] })"
                                .formatted(teams.get("Rivals"), friend.id(), blocker.id()),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(blocker.id()));

        assertThat(roster(teams.get("Rivals"))).isEmpty();
        assertThat(countFor("game_tag", gameId)).isZero();
        awaitEventPublicationsDrained();
        awaitNotificationCount(blocker.tester(), 0);
    }

    @Test
    void concurrentAdds_sameAccountToBothTeams_oneDuplicate_oneNotification() throws Exception {
        String gameId = loggerOnTeam1();
        Map<String, String> teams = teams(gameId);
        Account firstEditor = editor(gameId, "ahl-first-editor");
        Account secondEditor = editor(gameId, "ahl-second-editor");

        List<String> typenames;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.parseLong(gameId))) {
            gate.hold();
            Future<String> first =
                    pool.submit(() -> mutationTypename(firstEditor, addUserCall(teams.get("Hoopers"), friend)));
            Future<String> second =
                    pool.submit(() -> mutationTypename(secondEditor, addUserCall(teams.get("Rivals"), friend)));
            gate.awaitWaitersOn(GameLockSql.SINGLE_GAME, 2);
            gate.release();
            typenames =
                    List.of(first.get(WAITER_SECONDS, TimeUnit.SECONDS), second.get(WAITER_SECONDS, TimeUnit.SECONDS));
        }

        assertThat(typenames).containsExactlyInAnyOrder(ADDED, "InvalidInputError");
        assertThat(taggedBy(gameId, friend)).hasSize(1);
        assertThat(taggedBy(gameId, owner)).isEmpty();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void formerPlayerSide_deletedByTheOwner_thenAnotherAccountAdded_theLeaverRefused() {
        Account other = account("ahl-other");
        String gameId = logTennisSingles(owner, me(), guest("Dave"), true);
        assertThat(removeSinglesRow(owner, guestRowOf(gameId))).isEqualTo("RemoveGameParticipantResponse");
        assertThat(mutationTypename(owner, addIndividualCall(gameId, friend))).isEqualTo("AddGameParticipantResponse");
        Long friendRow = singlesRowOf(gameId, friend);
        assertThat(removeSinglesRow(friend, friendRow)).isEqualTo("RemoveGameParticipantResponse");
        assertThat(mutation(owner, addIndividualCall(gameId, other), "... on InvalidInputError { code }"))
                .containsEntry("code", "SIDE_SIZE");

        assertThat(removeSinglesRow(owner, friendRow)).isEqualTo("RemoveGameParticipantResponse");

        assertThat(refusedIds(owner, addIndividualCall(gameId, friend), "PlayerLeftGameError"))
                .containsExactly(String.valueOf(friend.id()));
        assertThat(mutationTypename(owner, addIndividualCall(gameId, other))).isEqualTo("AddGameParticipantResponse");
        assertThat(individualUserIds(gameId)).containsExactlyInAnyOrder(owner.id(), other.id());
        awaitNotificationCount(other.tester(), 1);
        assertThat(addedNotifications(other))
                .singleElement()
                .satisfies(notification -> assertAddedToGame(notification, gameId, owner));
    }

    @Test
    void blockedAccount_refused_onALoggedGame() {
        Account blocker = account("ahl-blocker");
        block(blocker, owner);
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");

        assertThat(refusedIds(owner, addUserCall(rivals, blocker), "PlayerNotAddableError"))
                .containsExactly(String.valueOf(blocker.id()));

        assertThat(roster(rivals)).isEmpty();
        assertThat(countFor("game_tag", gameId)).isZero();
    }

    @Test
    void addedToGame_gameRoster_hidesAMemberInABlock() {
        Account other = account("ahl-other");
        String gameId = loggerOnTeam1();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, addUserCall(teams.get("Hoopers"), other)))
                .isEqualTo(ADDED);
        block(other, friend);

        assertThat(mutationTypename(owner, addUserCall(teams.get("Rivals"), friend)))
                .isEqualTo(ADDED);

        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
        List<Map<String, Object>> notifications = friend.tester()
                .document("""
                        query {
                          notifications(first: 10) {
                            edges {
                              node {
                                __typename
                                ... on AddedToGameNotification {
                                  game {
                                    id
                                    participants(first: 10) { edges { node { ... on TeamInstance {
                                      name
                                      roster { __typename ... on User { id } ... on HiddenUser { id } }
                                    } } } }
                                  }
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get();
        assertThat(notifications.size()).as("notifications").isEqualTo(1);
        Map<String, Object> game = map(notifications.getFirst().get("game"));
        assertThat(gameId.equals(game.get("id")))
                .as("the notification is for the game")
                .isTrue();
        List<Map<String, Object>> hoopers = rosterOfTeamNamed(game, "Hoopers");

        assertThat(hoopers)
                .extracting(entry -> entry.get("__typename"))
                .as("roster types")
                .containsExactly("User", "HiddenUser");
        assertThat(String.valueOf(owner.id()).equals(hoopers.getFirst().get("id")))
                .as("the visible entry is the owner")
                .isTrue();
        assertThat(String.valueOf(other.id()).equals(hoopers.getLast().get("id")))
                .as("hidden entry carries the account id")
                .isFalse();
    }

    @Test
    void owner_addUserToTeamInstance_otherAccount_isAdded_andNotified() {
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");

        assertThat(mutationTypename(owner, addUserCall(rivals, friend))).isEqualTo(ADDED);

        assertThat(roster(rivals)).containsExactly(friend.id());
        assertAddedAndNotified(gameId, owner);
    }

    @Test
    void owner_addGameParticipant_otherAccount_isAdded_andNotified() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);
        assertThat(removeSinglesRow(owner, guestRowOf(gameId))).isEqualTo("RemoveGameParticipantResponse");

        assertThat(mutationTypename(owner, addIndividualCall(gameId, friend))).isEqualTo("AddGameParticipantResponse");

        assertThat(individualUserIds(gameId)).containsExactlyInAnyOrder(owner.id(), friend.id());
        assertAddedAndNotified(gameId, owner);
    }

    @Test
    void owner_updateGameParticipant_rosterWithAnotherAccount_isAdded_andNotified() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");

        assertThat(mutationTypename(
                        owner,
                        "updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s, %s] } })"
                                .formatted(hoopers, owner.id(), friend.id())))
                .isEqualTo("UpdateGameParticipantResponse");

        assertThat(roster(hoopers)).containsExactlyInAnyOrder(owner.id(), friend.id());
        assertAddedAndNotified(gameId, owner);
    }

    @Test
    void owner_createTeamWithAnotherAccount_isAdded_andNotified() {
        String gameId = loggerOnTeam1();

        assertThat(mutationTypename(
                        owner,
                        "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Third\", userIds: [%s] } })"
                                .formatted(gameId, friend.id())))
                .isEqualTo("AddGameParticipantResponse");

        assertThat(roster(teams(gameId).get("Third"))).containsExactly(friend.id());
        assertAddedAndNotified(gameId, owner);
    }

    @Test
    void updateGameParticipant_rosterWithAnUnknownAccount_playerNotAddable_nothingSaved() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");
        Long unknownId = unknownAccountId();

        assertThat(refusedIds(
                        owner,
                        "updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s, %s] } })"
                                .formatted(hoopers, owner.id(), unknownId),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(unknownId));

        assertThat(roster(hoopers)).containsExactly(owner.id());
        assertNoTagNoNotice(gameId);
    }

    @Test
    void updateGameParticipants_rosterWithAnUnknownAccount_playerNotAddable_nothingSaved() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");
        Long unknownId = unknownAccountId();

        assertThat(refusedIds(
                        owner,
                        "updateGameParticipants(input: { teamInstances: { teamInstances: ["
                                + "{ id: %s, userIds: [%s, %s] }] } })".formatted(hoopers, owner.id(), unknownId),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(unknownId));

        assertThat(roster(hoopers)).containsExactly(owner.id());
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addGameParticipant_teamWithAnUnknownAccount_playerNotAddable_nothingSaved() {
        String gameId = guestsOnly();
        Long unknownId = unknownAccountId();

        assertThat(refusedIds(
                        owner,
                        "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Third\", userIds: [%s, %s] } })"
                                .formatted(gameId, owner.id(), unknownId),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(unknownId));

        assertThat(teams(gameId)).containsOnlyKeys("Hoopers", "Rivals");
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addGameParticipants_teamWithAnUnknownAccount_playerNotAddable_nothingSaved() {
        String gameId = guestsOnly();
        Long unknownId = unknownAccountId();

        assertThat(refusedIds(
                        owner,
                        "addGameParticipants(input: { teamInstances: { gameId: %s, teamInstances: [%s] } })"
                                .formatted(
                                        gameId,
                                        "{ name: \"Third\", userIds: [%s, %s] }".formatted(owner.id(), unknownId)),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(unknownId));

        assertThat(teams(gameId)).containsOnlyKeys("Hoopers", "Rivals");
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addUserToTeamInstance_unknownAccount_onALoggedGame_userNotFound_nothingSaved() {
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");

        assertThat(mutationTypename(owner, addUserCall(rivals, new Account(null, unknownAccountId()))))
                .isEqualTo("UserNotFoundError");

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addUsersToTeamInstance_oneUnknownAmongExisting_onALoggedGame_userNotFound_nothingSaved() {
        Account second = account("ahl-second");
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");
        Long unknownId = unknownAccountId();

        assertThat(mutation(
                        owner,
                        addUsersCall(rivals, friend.id(), unknownId, second.id()),
                        "... on UserNotFoundError { message userId }"))
                .isEqualTo(mutation(
                        owner,
                        addUserCall(rivals, new Account(null, unknownId)),
                        "... on UserNotFoundError { message userId }"))
                .containsEntry("__typename", "UserNotFoundError")
                .containsEntry("userId", String.valueOf(unknownId));

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
        awaitNotificationCount(second.tester(), 0);
    }

    @Test
    void addUsersToTeamInstance_severalUnknown_onALoggedGame_namesTheLowest() {
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");
        Long lower = unknownAccountId();
        Long higher = lower + 1;

        assertThat(mutation(
                        owner, addUsersCall(rivals, higher, friend.id(), lower), "... on UserNotFoundError { userId }"))
                .containsEntry("__typename", "UserNotFoundError")
                .containsEntry("userId", String.valueOf(lower));

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addUsersToTeamInstance_allUnknown_onALoggedGame_namesTheLowest() {
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");
        Long lower = unknownAccountId();
        Long higher = lower + 1;

        assertThat(mutation(owner, addUsersCall(rivals, higher, lower), "... on UserNotFoundError { userId }"))
                .containsEntry("__typename", "UserNotFoundError")
                .containsEntry("userId", String.valueOf(lower));

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addUsersToTeamInstance_byAStranger_onALoggedGame_forbiddenWhetherOrNotTheAccountsExist() {
        Account stranger = account("ahl-stranger");
        String gameId = loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
        String rivals = teams(gameId).get("Rivals");
        Long unknownId = unknownAccountId();

        assertForbidden(stranger, addUsersCall(rivals, friend.id()));
        assertForbidden(stranger, addUsersCall(rivals, unknownId));
        assertForbidden(stranger, addUsersCall(rivals, friend.id(), unknownId));

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
    }

    @Test
    void addUsersToTeamInstance_unknownAndABlocker_onALoggedGame_playerNotAddableNamesTheBlocker() {
        Account blocker = account("ahl-blocker");
        block(blocker, owner);
        String gameId = loggerOnTeam1();
        String rivals = teams(gameId).get("Rivals");

        assertThat(refusedIds(owner, addUsersCall(rivals, blocker.id(), unknownAccountId()), "PlayerNotAddableError"))
                .containsExactly(String.valueOf(blocker.id()));

        assertThat(roster(rivals)).isEmpty();
        assertNoTagNoNotice(gameId);
    }

    @Test
    void logGame_withAFriend_friendNotifiedOnce_loggerNever() {
        String gameId = logTennisSingles(owner, me(), player(friend), false);

        assertThat(individualUserIds(gameId)).containsExactlyInAnyOrder(owner.id(), friend.id());
        assertAddedAndNotified(gameId, owner);
        assertThat(noticeCount(gameId, friend)).isOne();
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void logGame_withTwoFriends_oneTagEach_taggedByTheLogger() {
        Account second = account("ahl-second");

        String gameId =
                logBasketball(owner, named("Hoopers", me(), player(friend)), named("Rivals", player(second)), false);

        assertThat(countFor("game_tag", gameId)).isEqualTo(2);
        assertThat(taggedBy(gameId, friend)).containsExactly(owner.id());
        assertThat(taggedBy(gameId, second)).containsExactly(owner.id());
        assertThat(taggedBy(gameId, owner)).isEmpty();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 1);
        awaitNotificationCount(second.tester(), 1);
        awaitNotificationCount(owner.tester(), 0);
    }

    @Test
    void logGame_sameAccountOnBothSides_duplicateAtTheSecondPlace_nothingSaved() {
        assertInvalidInput(
                owner,
                logGameCall(TENNIS_SINGLES, player(friend), player(friend)),
                "sides[1].players[0].userId",
                "DUPLICATE_PLAYER");

        assertNothingSaved();
    }

    @Test
    void logGame_unknownAccount_userNotFound_nothingSaved() {
        Long unknownId = unknownAccountId();

        assertThat(mutation(
                        owner,
                        logGameCall(TENNIS_SINGLES, me(), player(new Account(null, unknownId))),
                        "... on UserNotFoundError { message userId }"))
                .containsEntry("__typename", "UserNotFoundError")
                .containsEntry("message", "This account doesn't exist.")
                .containsEntry("userId", String.valueOf(unknownId));

        assertNothingSaved();
    }

    @Test
    void logGame_blockedAccount_playerNotAddable_nothingSaved() {
        Account blocker = account("ahl-blocker");
        block(blocker, owner);

        assertThat(refusedIds(
                        owner,
                        logGameCall(BASKETBALL, named("Hoopers", me(), player(friend)), player(blocker)),
                        "PlayerNotAddableError"))
                .containsExactly(String.valueOf(blocker.id()));

        assertNothingSaved();
        awaitNotificationCount(blocker.tester(), 0);
    }

    @Test
    void logGame_doublesWithTwoFriendsOnOneSide_sideSize() {
        Account second = account("ahl-second");

        assertInvalidInput(
                owner,
                logGameCall(
                        "{ tennis: { format: DOUBLES } }",
                        named(null, me(), player(friend), player(second)),
                        guest("Ann")),
                "sides[0]",
                "SIDE_SIZE");

        assertNothingSaved();
    }

    @Test
    void logGame_singlesWithAFriend_friendCanLeave_sideBecomesFormerPlayer() {
        String gameId = logTennisSingles(owner, me(), player(friend), true);
        Long friendRow = singlesRowOf(gameId, friend);

        assertThat(removeSinglesRow(friend, friendRow)).isEqualTo("RemoveGameParticipantResponse");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT user_id, vacated_at FROM individual_participant WHERE id = ?", friendRow);
        assertThat(row.get("user_id")).isNull();
        assertThat(row.get("vacated_at")).isNotNull();
        assertThat(individualUserIds(gameId)).containsExactlyInAnyOrder(owner.id(), null);
        assertThat(taggedBy(gameId, friend)).isEmpty();
        assertThat(countFor("game_self_removal", gameId)).isOne();
    }

    @Test
    void selfRemovedUsers_ownerAndEditorSeeTheLeaver_playerAndLinkViewerSeeNothing() {
        Account player = account("ahl-player");
        Account stranger = account("ahl-stranger");
        String gameId = loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
        Map<String, String> teams = teams(gameId);
        Account editor = editor(gameId, "ahl-editor");
        assertThat(mutationTypename(owner, addUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo(ADDED);
        assertThat(mutationTypename(owner, addUserCall(teams.get("Rivals"), player)))
                .isEqualTo(ADDED);
        assertThat(mutationTypename(friend, removeUserCall(teams.get("Hoopers"), friend)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
        String token = tokenOf(owner, gameId);

        assertThat(selfRemovedUserIds(owner.tester(), gameId, null)).containsExactly(String.valueOf(friend.id()));
        assertThat(selfRemovedUserIds(editor.tester(), gameId, null)).containsExactly(String.valueOf(friend.id()));
        assertThat(selfRemovedUserIds(player.tester(), gameId, null)).isEmpty();
        assertThat(selfRemovedUserIds(stranger.tester(), gameId, token)).isEmpty();
        assertThat(selfRemovedUserIds(graphQlTester, gameId, token)).isEmpty();
    }

    @Test
    void selfRemovedUsers_afterTheLeaverIsBackAsManager_isEmpty() {
        String gameId = loggerOnTeam1();
        String hoopers = teams(gameId).get("Hoopers");
        assertThat(mutationTypename(owner, addUserCall(hoopers, friend))).isEqualTo(ADDED);
        promote(gameId, friend);
        assertThat(mutationTypename(friend, removeUserCall(hoopers, friend)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
        assertThat(selfRemovedUserIds(friend.tester(), gameId, null)).containsExactly(String.valueOf(friend.id()));

        assertThat(mutationTypename(friend, addUserCall(hoopers, friend))).isEqualTo(ADDED);

        assertThat(selfRemovedUserIds(owner.tester(), gameId, null)).isEmpty();
        assertThat(selfRemovedUserIds(friend.tester(), gameId, null)).isEmpty();
    }

    private static List<String> selfRemovedUserIds(HttpGraphQlTester viewer, String gameId, String token) {
        Map<String, Object> game = viewer.document("""
                        query($id: ID!, $token: String) {
                          game(id: $id, token: $token) { id selfRemovedUsers { id } }
                        }
                        """)
                .variable("id", gameId)
                .variable("token", token)
                .execute()
                .path("game")
                .entity(MAP)
                .get();
        assertThat(game).containsEntry("id", gameId);
        return ((List<?>) game.get("selfRemovedUsers"))
                .stream().map(user -> (String) map(user).get("id")).toList();
    }

    private String logGameCall(String sport, LogSide one, LogSide two) {
        return "logGame(input: %s)"
                .formatted(input(sport, yesterdayInChicago(), side(owner, one, null), side(owner, two, null), ""));
    }

    private void assertNothingSaved() {
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game", Long.class))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_tag", Long.class))
                .isZero();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 0);
    }

    private void assertAddedAndNotified(String gameId, Account addedBy) {
        awaitEventPublicationsDrained();
        assertThat(taggedBy(gameId, friend)).containsExactly(addedBy.id());
        awaitNotificationCount(friend.tester(), 1);
        assertThat(addedNotifications(friend))
                .singleElement()
                .satisfies(notification -> assertAddedToGame(notification, gameId, addedBy));
    }

    private static void assertAddedToGame(Map<String, Object> notification, String gameId, Account addedBy) {
        assertThat(notification).containsEntry("__typename", "AddedToGameNotification");
        assertThat(map(notification.get("game"))).containsEntry("id", gameId);
        assertThat(map(notification.get("addedBy"))).containsEntry("id", String.valueOf(addedBy.id()));
    }

    private static List<Map<String, Object>> addedNotifications(Account recipient) {
        return recipient
                .tester()
                .document("""
                        query {
                          notifications(first: 10) {
                            edges {
                              node {
                                __typename
                                ... on AddedToGameNotification { game { id } addedBy { id } }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rosterOfTeamNamed(Map<String, Object> game, String teamName) {
        for (Object edge : (List<?>) map(game.get("participants")).get("edges")) {
            Map<String, Object> node = map(map(edge).get("node"));
            if (teamName.equals(node.get("name"))) {
                return (List<Map<String, Object>>) node.get("roster");
            }
        }
        return List.of();
    }

    private String loggerOnTeam1() {
        return logBasketball(owner, named("Hoopers", me()), named("Rivals", guest("Ann")), false);
    }

    private String guestsOnly() {
        return logBasketball(owner, named("Hoopers", guest("Bo")), named("Rivals", guest("Ann")), false);
    }

    private Long unknownAccountId() {
        return friend.id() + 1_000_000;
    }

    private void assertNoTagNoNotice(String gameId) {
        assertThat(countFor("game_tag", gameId)).isZero();
        assertThat(countFor("game_add_notice", gameId)).isZero();
        awaitEventPublicationsDrained();
        awaitNotificationCount(friend.tester(), 0);
    }

    private Map<String, String> teams(String gameId) {
        List<Map<String, Object>> nodes = owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { ... on TeamInstance { id name } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node")
                .entityList(MAP)
                .get();
        Map<String, String> idsByName = new HashMap<>();
        for (Map<String, Object> node : nodes) {
            idsByName.put((String) node.get("name"), (String) node.get("id"));
        }
        return idsByName;
    }

    private Account editor(String gameId, String sub) {
        Account editor = account(sub);
        promote(gameId, editor);
        return editor;
    }

    private void promote(String gameId, Account account) {
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, account.id())))
                .isEqualTo("AddGameEditorResponse");
    }

    private List<Long> roster(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? ORDER BY user_id",
                Long.class,
                Long.parseLong(teamId));
    }

    private List<Long> taggedBy(String gameId, Account tagged) {
        return jdbcTemplate.queryForList(
                "SELECT tagged_by_id FROM game_tag WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                tagged.id());
    }

    private long noticeCount(String gameId, Account recipient) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_add_notice WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                recipient.id());
    }

    private long basketballStatsCount(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM basketball_stats WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }

    private long countFor(String table, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private Long guestRowOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM individual_participant WHERE game_id = ? AND user_id IS NULL",
                Long.class,
                Long.parseLong(gameId));
    }

    private Long singlesRowOf(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM individual_participant WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }

    private List<Long> individualUserIds(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM individual_participant WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private static String removeSinglesRow(Account caller, Long rowId) {
        return mutationTypename(caller, "removeGameParticipant(input: { individual: { id: %s } })".formatted(rowId));
    }

    private static List<String> refusedIds(Account caller, String call, String errorType) {
        Map<String, Object> result = mutation(caller, call, "... on %s { userIds }".formatted(errorType));
        assertThat(result).containsEntry("__typename", errorType);
        @SuppressWarnings("unchecked")
        List<String> userIds = (List<String>) result.get("userIds");
        return userIds;
    }

    private static void assertForbidden(Account caller, String call) {
        GraphQlTester.Response response = caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute();
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .containsExactly("FORBIDDEN"));
        response.path("$.data").valueIsNull();
    }

    private static void block(Account blocker, Account blocked) {
        assertThat(mutationTypename(blocker, "blockUser(input: { userId: %s })".formatted(blocked.id())))
                .isEqualTo("BlockUserResponse");
    }

    private static String addUserCall(String teamId, Account account) {
        return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String addUsersCall(String teamId, Long... userIds) {
        return "addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] })"
                .formatted(teamId, Arrays.stream(userIds).map(String::valueOf).collect(Collectors.joining(", ")));
    }

    private static String removeUserCall(String teamId, Account account) {
        return "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String addIndividualCall(String gameId, Account account) {
        return "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, account.id());
    }
}
