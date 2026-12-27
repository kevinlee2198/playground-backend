package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import reactor.core.Disposable;
import reactor.core.Disposables;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class ChatEventsSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration SILENCE = Duration.ofSeconds(2);
    private static final String WARM_UP = "warm-up-";
    private static final Duration WARM_UP_WAIT = Duration.ofSeconds(1);
    private static final int MAX_WARM_UPS = 10;

    private static final String CHAT_EVENTS = """
            subscription {
              chatEvents {
                __typename
                chatRoomId
                createdDate
                chatRoom { id members(first: 10) { edges { node { user { id } } } } }
                ... on ChatRoomMemberAddedEvent { member { id role joinedDate user { id username displayName viewerFollowsUser } } }
                ... on ChatRoomMemberRemovedEvent { userId }
                ... on ChatMessageEvent {
                  chatMessage {
                    __typename
                    ... on MemberJoinedChatMessage { member { id } }
                    ... on MemberLeftChatMessage { member { id } }
                    ... on TextChatMessage { content }
                  }
                }
              }
            }
            """;

    private static final String CHAT_EVENT_ROOMS = """
            subscription { chatEvents { __typename chatRoomId chatRoom { id } } }
            """;

    private final Disposable.Composite subscriptions = Disposables.composite();

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void disposeSubscriptions() {
        subscriptions.dispose();
    }

    @Nested
    class ManualMembership {

        @Test
        void memberAdded_reachesEveryMemberAndTheNewcomer_withTheFullMember() throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-add-owner");
            HttpGraphQlTester member = provisionedTester("ce-add-member");
            HttpGraphQlTester newcomer = provisionedTester("ce-add-newcomer");
            Long ownerId = getCurrentUserId(owner);
            Long memberId = getCurrentUserId(member);
            Long newcomerId = getCurrentUserId(newcomer);
            makeMutualFollows(owner, ownerId, newcomer, newcomerId);
            makeMutualFollows(owner, member);
            String roomId = createGroupChat(owner, memberId);

            Listener ownerEvents = listen("ce-add-owner");
            Listener memberEvents = listen("ce-add-member");
            Listener newcomerEvents = listen("ce-add-newcomer");
            awaitListening(owner, new Long[] {memberId, newcomerId}, ownerEvents, memberEvents, newcomerEvents);

            String newMemberId = addChatRoomMember(owner, roomId, newcomerId);

            for (Listener listener : new Listener[] {ownerEvents, memberEvents, newcomerEvents}) {
                GraphQlTester.Response added = listener.next();
                assertAddedEvent(added, roomId, newMemberId, newcomerId, "ce-add-newcomer");
                GraphQlTester.Response joined = listener.next();
                joined.path("chatEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("ChatMessageSentEvent")
                        .path("chatEvents.chatMessage.__typename")
                        .entity(String.class)
                        .isEqualTo("MemberJoinedChatMessage")
                        .path("chatEvents.chatMessage.member.id")
                        .entity(String.class)
                        .isEqualTo(newcomerId.toString());
                listener.assertAlive();
            }
        }

        @Test
        void memberRemoved_reachesRemainingMembersAndThePersonRemoved_whoHearsNothingMore()
                throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-rm-owner");
            HttpGraphQlTester bystander = provisionedTester("ce-rm-bystander");
            HttpGraphQlTester removed = provisionedTester("ce-rm-removed");
            Long bystanderId = getCurrentUserId(bystander);
            Long removedId = getCurrentUserId(removed);
            makeMutualFollows(owner, bystander);
            makeMutualFollows(owner, removed);
            String roomId = createGroupChat(owner, bystanderId, removedId);

            Listener ownerEvents = listen("ce-rm-owner");
            Listener bystanderEvents = listen("ce-rm-bystander");
            Listener removedEvents = listen("ce-rm-removed");
            awaitListening(owner, new Long[] {bystanderId, removedId}, ownerEvents, bystanderEvents, removedEvents);

            removeChatRoomMember(owner, roomId, removedId);

            for (Listener listener : new Listener[] {ownerEvents, bystanderEvents}) {
                assertRemovedEventForRemainingMember(listener.next(), roomId, removedId);
                assertMemberLeftMessage(listener.next(), removedId);
            }
            assertRemovedEventForThePersonRemoved(removedEvents.next(), roomId, removedId);

            sendText(owner, roomId, "after the removal");
            for (Listener listener : new Listener[] {ownerEvents, bystanderEvents}) {
                listener.next()
                        .path("chatEvents.chatMessage.content")
                        .entity(String.class)
                        .isEqualTo("after the removal");
            }
            removedEvents.assertSilent();
            ownerEvents.assertAlive();
            bystanderEvents.assertAlive();
            removedEvents.assertAlive();
        }

        @Test
        void memberLeft_reachesRemainingMembersAndEveryDeviceOfThePersonWhoLeft() throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-leave-owner");
            HttpGraphQlTester leaver = provisionedTester("ce-leave-leaver");
            Long leaverId = getCurrentUserId(leaver);
            makeMutualFollows(owner, leaver);
            String roomId = createGroupChat(owner, leaverId);

            Listener ownerEvents = listen("ce-leave-owner");
            Listener leaverPhone = listen("ce-leave-leaver");
            Listener leaverLaptop = listen("ce-leave-leaver");
            awaitListening(owner, new Long[] {leaverId}, ownerEvents, leaverPhone, leaverLaptop);

            leaver.document("""
                            mutation { leaveChatRoom(input: { chatRoomId: %s }) { __typename } }
                            """.formatted(roomId))
                    .execute()
                    .path("leaveChatRoom.__typename")
                    .entity(String.class)
                    .isEqualTo("LeaveChatRoomResponse");

            assertRemovedEventForRemainingMember(ownerEvents.next(), roomId, leaverId);
            assertMemberLeftMessage(ownerEvents.next(), leaverId);
            assertRemovedEventForThePersonRemoved(leaverPhone.next(), roomId, leaverId);
            assertRemovedEventForThePersonRemoved(leaverLaptop.next(), roomId, leaverId);
            leaverPhone.assertSilent();
            leaverLaptop.assertSilent();
        }

        @Test
        void eventsWaitingForSomeoneRemovedSinceThen_carryNoRoom() throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-late-owner");
            HttpGraphQlTester late = provisionedTester("ce-late-removed");
            HttpGraphQlTester newcomer = provisionedTester("ce-late-newcomer");
            Long ownerId = getCurrentUserId(owner);
            Long lateId = getCurrentUserId(late);
            Long newcomerId = getCurrentUserId(newcomer);
            makeMutualFollows(owner, ownerId, newcomer, newcomerId);
            makeMutualFollows(owner, late);
            String roomId = createGroupChat(owner, lateId);

            Listener ownerEvents = listen("ce-late-owner");
            awaitListening(owner, new Long[] {newcomerId}, ownerEvents);

            addChatRoomMember(owner, roomId, newcomerId);
            ownerEvents.next();
            ownerEvents.next();
            removeChatRoomMember(owner, roomId, lateId);
            ownerEvents.next();
            ownerEvents.next();

            Listener lateEvents = listen("ce-late-removed", CHAT_EVENT_ROOMS);
            for (String typename :
                    new String[] {"ChatRoomMemberAddedEvent", "ChatMessageSentEvent", "ChatRoomMemberRemovedEvent"}) {
                lateEvents
                        .next()
                        .errors()
                        .verify()
                        .path("chatEvents.__typename")
                        .entity(String.class)
                        .isEqualTo(typename)
                        .path("chatEvents.chatRoomId")
                        .entity(String.class)
                        .isEqualTo(roomId)
                        .path("chatEvents.chatRoom")
                        .valueIsNull();
            }
            lateEvents.assertAlive();
        }
    }

    @Nested
    class SyncedMembership {

        @Test
        void groupMemberAddedThenRemoved_reachesTheRoomAndThePersonConcerned() throws InterruptedException {
            HttpGraphQlTester admin = provisionedTester("ce-sync-admin");
            HttpGraphQlTester joiner = provisionedTester("ce-sync-joiner");
            Long joinerId = getCurrentUserId(joiner);
            Long groupId = Long.parseLong(admin.document("""
                            mutation {
                              createGroup(input: { name: "Chat Events Group", timezone: "America/New_York" }) {
                                ... on CreateGroupResponse { group { id } }
                              }
                            }
                            """)
                    .execute()
                    .path("createGroup.group.id")
                    .entity(String.class)
                    .get());

            assertSyncedAddThenRemove(
                    admin,
                    "ce-sync-admin",
                    joinerId,
                    "ce-sync-joiner",
                    () -> admin.document("""
                                    mutation {
                                      addGroupMember(input: { groupId: %d, recipient: { userId: %d } }) { __typename }
                                    }
                                    """.formatted(groupId, joinerId))
                            .execute()
                            .path("addGroupMember.__typename")
                            .entity(String.class)
                            .isEqualTo("AddGroupMemberResponse"),
                    () -> admin.document("""
                                    mutation {
                                      removeGroupMember(input: { groupId: %d, userId: %d }) { __typename }
                                    }
                                    """.formatted(groupId, joinerId))
                            .execute()
                            .path("removeGroupMember.__typename")
                            .entity(String.class)
                            .isEqualTo("RemoveGroupMemberResponse"));
        }

        @Test
        void leagueMemberAddedThenRemoved_reachesTheRoomAndThePersonConcerned() throws InterruptedException {
            HttpGraphQlTester admin = provisionedTester("ce-league-admin");
            HttpGraphQlTester joiner = provisionedTester("ce-league-joiner");
            Long joinerId = getCurrentUserId(joiner);
            LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
            String leagueId = fixtures.createLeague(
                    fixtures.createOrganization("Chat Events Org"), "Chat Events League", "PUBLIC");

            assertSyncedAddThenRemove(
                    admin,
                    "ce-league-admin",
                    joinerId,
                    "ce-league-joiner",
                    () -> fixtures.addMember(leagueId, joiner, joinerId),
                    () -> fixtures.removeMember(leagueId, joinerId));
        }

        private void assertSyncedAddThenRemove(
                HttpGraphQlTester admin,
                String adminSub,
                Long joinerId,
                String joinerSub,
                Runnable addJoiner,
                Runnable removeJoiner)
                throws InterruptedException {
            Listener adminEvents = listen(adminSub);
            Listener joinerEvents = listen(joinerSub);
            makeMutualFollows(admin, authenticatedTester(joinerSub));
            awaitListening(admin, new Long[] {joinerId}, adminEvents, joinerEvents);

            addJoiner.run();

            GraphQlTester.Response adminAdded = adminEvents.next();
            String roomId = adminAdded
                    .path("chatEvents.chatRoomId")
                    .entity(String.class)
                    .get();
            String joinerMemberId =
                    adminAdded.path("chatEvents.member.id").entity(String.class).get();
            assertAddedEvent(adminAdded, roomId, joinerMemberId, joinerId, joinerSub);
            assertAddedEvent(joinerEvents.next(), roomId, joinerMemberId, joinerId, joinerSub);
            adminEvents.next();
            joinerEvents.next();

            removeJoiner.run();

            assertRemovedEventForRemainingMember(adminEvents.next(), roomId, joinerId);
            assertMemberLeftMessage(adminEvents.next(), joinerId);
            assertRemovedEventForThePersonRemoved(joinerEvents.next(), roomId, joinerId);
            joinerEvents.assertSilent();
        }
    }

    @Nested
    class AcrossABlock {

        @Test
        void aMessageOfABlockedPerson_isDelivered_withoutReadingTheBlocks() throws InterruptedException {
            HttpGraphQlTester sender = provisionedTester("ce-block-sender");
            Long viewerId = getCurrentUserId(authenticatedTester("ce-block-viewer"));
            Long senderId = getCurrentUserId(sender);
            makeMutualFollows(sender, authenticatedTester("ce-block-viewer"));
            String roomId = createGroupChat(sender, viewerId);
            Listener viewerEvents = listen("ce-block-viewer");
            awaitListening(sender, new Long[] {viewerId}, viewerEvents);
            authenticatedTester("ce-block-viewer")
                    .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(senderId))
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockUserResponse");

            Statements statements = StatementCounter.statementsOnEveryThread(() -> {
                sendText(sender, roomId, "Hello");
                Awaitility.await()
                        .atMost(PUSH_TIMEOUT)
                        .until(() -> !viewerEvents.pushes().isEmpty());
            });

            viewerEvents
                    .next()
                    .path("chatEvents.chatMessage.content")
                    .entity(String.class)
                    .isEqualTo("Hello");
            assertThat(statements.statements())
                    .isNotEmpty()
                    .noneMatch(statement -> statement.sql().contains("user_block"));
        }
    }

    @Nested
    class ChangedMessages {

        private static final String MESSAGE_EVENTS = """
                subscription {
                  chatEvents {
                    __typename
                    ... on ChatMessageEvent {
                      chatMessage {
                        ... on UserChatMessage { id deletedDate }
                        ... on TextChatMessage { content }
                        ... on MediaChatMessage { caption resource { id } }
                      }
                    }
                  }
                }
                """;

        @Test
        void textEditedTwice_eachEventCarriesTheTextOfItsEdit() throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-edit-owner");
            HttpGraphQlTester member = provisionedTester("ce-edit-member");
            Long memberId = getCurrentUserId(member);
            makeMutualFollows(owner, member);
            String roomId = createGroupChat(owner, memberId);
            Listener memberEvents = listen("ce-edit-member", MESSAGE_EVENTS);
            awaitListening(owner, new Long[] {memberId}, memberEvents);
            String messageId =
                    sendMessage(owner, "textMessage: { chatRoomId: %s, content: \"At six\" }".formatted(roomId));
            memberEvents.next();

            for (String content : new String[] {"At seven", "At eight"}) {
                editText(owner, messageId, content);

                memberEvents
                        .next()
                        .errors()
                        .verify()
                        .path("chatEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("ChatMessageUpdatedEvent")
                        .path("chatEvents.chatMessage.content")
                        .entity(String.class)
                        .isEqualTo(content);
            }
        }

        @Test
        void deletedText_eventCarriesNoText_andASecondDeleteSendsNothing() throws InterruptedException {
            HttpGraphQlTester owner = provisionedTester("ce-del-owner");
            HttpGraphQlTester member = provisionedTester("ce-del-member");
            Long memberId = getCurrentUserId(member);
            makeMutualFollows(owner, member);
            String roomId = createGroupChat(owner, memberId);
            Listener memberEvents = listen("ce-del-member", MESSAGE_EVENTS);
            awaitListening(owner, new Long[] {memberId}, memberEvents);
            String messageId =
                    sendMessage(owner, "textMessage: { chatRoomId: %s, content: \"Take it back\" }".formatted(roomId));
            memberEvents.next();

            deleteMessage(owner, messageId);

            assertDeletedEvent(memberEvents.next(), messageId)
                    .path("chatEvents.chatMessage.content")
                    .valueIsNull();

            deleteMessage(owner, messageId);

            memberEvents.assertSilent();
        }

        @Test
        void deletedMedia_eventCarriesNoCaptionAndNoFile() throws InterruptedException {
            UploadTestFixtures fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
            fixtures.stubPresign();
            fixtures.stubObjectPresent();
            HttpGraphQlTester owner = provisionedTester("ce-del-media-owner");
            HttpGraphQlTester member = provisionedTester("ce-del-media-member");
            Long memberId = getCurrentUserId(member);
            makeMutualFollows(owner, member);
            String roomId = createGroupChat(owner, memberId);
            Listener memberEvents = listen("ce-del-media-member", MESSAGE_EVENTS);
            awaitListening(owner, new Long[] {memberId}, memberEvents);
            String resourceId =
                    fixtures.requestUpload(owner, "chatMedia: { chatRoomId: %s }".formatted(roomId), "image/png");
            String messageId = sendMessage(
                    owner,
                    "mediaMessage: { chatRoomId: %s, resourceId: %s, caption: \"Not for long\" }"
                            .formatted(roomId, resourceId));
            memberEvents.next();

            deleteMessage(owner, messageId);

            assertDeletedEvent(memberEvents.next(), messageId)
                    .path("chatEvents.chatMessage.caption")
                    .valueIsNull()
                    .path("chatEvents.chatMessage.resource")
                    .valueIsNull();
        }

        private GraphQlTester.Path assertDeletedEvent(GraphQlTester.Response push, String messageId) {
            return push.errors()
                    .verify()
                    .path("chatEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("ChatMessageDeletedEvent")
                    .path("chatEvents.chatMessage.id")
                    .entity(String.class)
                    .isEqualTo(messageId)
                    .path("chatEvents.chatMessage.deletedDate")
                    .hasValue();
        }

        private String sendMessage(HttpGraphQlTester sender, String input) {
            return sender.document("""
                            mutation { sendChatMessage(input: { %s }) {
                              ... on SendChatMessageResponse { chatMessage { id } }
                            } }
                            """.formatted(input))
                    .execute()
                    .errors()
                    .verify()
                    .path("sendChatMessage.chatMessage.id")
                    .entity(String.class)
                    .get();
        }

        private void editText(HttpGraphQlTester sender, String messageId, String content) {
            sender.document("""
                            mutation {
                              updateChatMessage(input: { textMessage: { id: %s, content: "%s" } }) { __typename }
                            }
                            """.formatted(messageId, content))
                    .execute()
                    .errors()
                    .verify()
                    .path("updateChatMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateChatMessageResponse");
        }

        private void deleteMessage(HttpGraphQlTester sender, String messageId) {
            sender.document("""
                            mutation { deleteChatMessage(input: { id: %s }) { __typename } }
                            """.formatted(messageId))
                    .execute()
                    .errors()
                    .verify()
                    .path("deleteChatMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("DeleteChatMessageResponse");
        }
    }

    private void assertAddedEvent(
            GraphQlTester.Response response, String roomId, String memberId, Long userId, String username) {
        response.errors()
                .verify()
                .path("chatEvents.__typename")
                .entity(String.class)
                .isEqualTo("ChatRoomMemberAddedEvent")
                .path("chatEvents.chatRoomId")
                .entity(String.class)
                .isEqualTo(roomId)
                .path("chatEvents.chatRoom.id")
                .entity(String.class)
                .isEqualTo(roomId)
                .path("chatEvents.chatRoom.members.edges[*].node.user.id")
                .entityList(String.class)
                .contains(userId.toString())
                .path("chatEvents.member.id")
                .entity(String.class)
                .isEqualTo(memberId)
                .path("chatEvents.member.role")
                .entity(String.class)
                .isEqualTo("MEMBER")
                .path("chatEvents.member.joinedDate")
                .hasValue()
                .path("chatEvents.member.user.id")
                .entity(String.class)
                .isEqualTo(userId.toString())
                .path("chatEvents.member.user.username")
                .entity(String.class)
                .isEqualTo(username)
                .path("chatEvents.member.user.displayName")
                .hasValue()
                .path("chatEvents.member.user.viewerFollowsUser")
                .hasValue();
    }

    private void assertRemovedEventForRemainingMember(GraphQlTester.Response response, String roomId, Long userId) {
        response.errors()
                .verify()
                .path("chatEvents.__typename")
                .entity(String.class)
                .isEqualTo("ChatRoomMemberRemovedEvent")
                .path("chatEvents.chatRoomId")
                .entity(String.class)
                .isEqualTo(roomId)
                .path("chatEvents.chatRoom.id")
                .entity(String.class)
                .isEqualTo(roomId)
                .path("chatEvents.userId")
                .entity(String.class)
                .isEqualTo(userId.toString());
    }

    private void assertRemovedEventForThePersonRemoved(GraphQlTester.Response response, String roomId, Long userId) {
        response.errors()
                .verify()
                .path("chatEvents.__typename")
                .entity(String.class)
                .isEqualTo("ChatRoomMemberRemovedEvent")
                .path("chatEvents.chatRoomId")
                .entity(String.class)
                .isEqualTo(roomId)
                .path("chatEvents.chatRoom")
                .valueIsNull()
                .path("chatEvents.userId")
                .entity(String.class)
                .isEqualTo(userId.toString());
    }

    private void assertMemberLeftMessage(GraphQlTester.Response response, Long userId) {
        response.errors()
                .verify()
                .path("chatEvents.__typename")
                .entity(String.class)
                .isEqualTo("ChatMessageSentEvent")
                .path("chatEvents.chatMessage.__typename")
                .entity(String.class)
                .isEqualTo("MemberLeftChatMessage")
                .path("chatEvents.chatMessage.member.id")
                .entity(String.class)
                .isEqualTo(userId.toString());
    }

    private void awaitListening(HttpGraphQlTester sender, Long[] otherMemberIds, Listener... listeners)
            throws InterruptedException {
        String roomId = createGroupChat(sender, otherMemberIds);
        Map<Listener, Integer> firstWarmUpSeen = new IdentityHashMap<>();
        int sent = 0;
        while (firstWarmUpSeen.size() < listeners.length) {
            assertThat(sent).as("warm-ups sent before every listener had one").isLessThan(MAX_WARM_UPS);
            sent++;
            sendText(sender, roomId, WARM_UP + sent);
            for (Listener listener : listeners) {
                if (!firstWarmUpSeen.containsKey(listener)) {
                    GraphQlTester.Response push =
                            listener.pushes().poll(WARM_UP_WAIT.toMillis(), TimeUnit.MILLISECONDS);
                    if (push != null) {
                        firstWarmUpSeen.put(listener, warmUpNumber(push));
                    }
                }
            }
        }
        for (Listener listener : listeners) {
            for (int later = firstWarmUpSeen.get(listener) + 1; later <= sent; later++) {
                assertThat(warmUpNumber(listener.next())).isEqualTo(later);
            }
        }
    }

    private static int warmUpNumber(GraphQlTester.Response push) {
        String content =
                push.path("chatEvents.chatMessage.content").entity(String.class).get();
        assertThat(content).startsWith(WARM_UP);
        return Integer.parseInt(content.substring(WARM_UP.length()));
    }

    private String createGroupChat(HttpGraphQlTester owner, Long... memberIds) {
        StringBuilder ids = new StringBuilder();
        for (Long id : memberIds) {
            ids.append(id).append(' ');
        }
        return owner.document("""
                        mutation { createGroupChat(input: { name: "Chat Events", userIds: [%s] }) {
                          ... on CreateGroupChatResponse { chatRoom { id } }
                        } }
                        """.formatted(ids))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String addChatRoomMember(HttpGraphQlTester owner, String roomId, Long userId) {
        return owner.document("""
                        mutation { addChatRoomMember(input: { chatRoomId: %s, userId: %d }) {
                          ... on AddChatRoomMemberResponse { member { id } }
                        } }
                        """.formatted(roomId, userId))
                .execute()
                .path("addChatRoomMember.member.id")
                .entity(String.class)
                .get();
    }

    private void removeChatRoomMember(HttpGraphQlTester owner, String roomId, Long userId) {
        owner.document("""
                        mutation { removeChatRoomMember(input: { chatRoomId: %s, userId: %d }) { __typename } }
                        """.formatted(roomId, userId))
                .execute()
                .path("removeChatRoomMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveChatRoomMemberResponse");
    }

    private void sendText(HttpGraphQlTester sender, String roomId, String content) {
        sender.document("""
                        mutation { sendChatMessage(input: { textMessage: { chatRoomId: %s, content: "%s" } }) {
                          __typename
                        } }
                        """.formatted(roomId, content))
                .execute()
                .path("sendChatMessage.__typename")
                .entity(String.class)
                .isEqualTo("SendChatMessageResponse");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private Listener listen(String keycloakSub) {
        return listen(keycloakSub, CHAT_EVENTS);
    }

    private Listener listen(String keycloakSub, String document) {
        Listener listener = new Listener(new LinkedBlockingQueue<>(), new AtomicReference<>());
        subscriptions.add(authenticatedWsTester(keycloakSub)
                .document(document)
                .executeSubscription()
                .toFlux()
                .subscribe(
                        listener.pushes()::add,
                        listener.ended()::set,
                        () -> listener.ended().set(new IllegalStateException("completed"))));
        return listener;
    }

    private record Listener(BlockingQueue<GraphQlTester.Response> pushes, AtomicReference<Throwable> ended) {

        GraphQlTester.Response next() throws InterruptedException {
            GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            assertThat(push)
                    .as("subscription push (stream ended with %s)", ended.get())
                    .isNotNull();
            return push;
        }

        void assertSilent() throws InterruptedException {
            assertThat(pushes.poll(SILENCE.toMillis(), TimeUnit.MILLISECONDS))
                    .as("no further push")
                    .isNull();
        }

        void assertAlive() {
            assertThat(ended.get()).as("subscription still open").isNull();
        }
    }
}
