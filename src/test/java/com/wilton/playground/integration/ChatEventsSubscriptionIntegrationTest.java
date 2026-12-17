package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;
import reactor.core.Disposables;

class ChatEventsSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration SILENCE = Duration.ofSeconds(2);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String CHAT_EVENTS = """
            subscription {
              chatEvents {
                __typename
                chatRoomId
                createdDate
                chatRoom { id }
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

    private final Disposable.Composite subscriptions = Disposables.composite();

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
            String roomId = createGroupChat(owner, memberId);

            Listener ownerEvents = listen("ce-add-owner");
            Listener memberEvents = listen("ce-add-member");
            Listener newcomerEvents = listen("ce-add-newcomer");
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            String newMemberId = owner.document("""
                            mutation { addChatRoomMember(input: { chatRoomId: %s, userId: %d }) {
                              ... on AddChatRoomMemberResponse { member { id } }
                            } }
                            """.formatted(roomId, newcomerId))
                    .execute()
                    .path("addChatRoomMember.member.id")
                    .entity(String.class)
                    .get();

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
            String roomId = createGroupChat(owner, bystanderId, removedId);

            Listener ownerEvents = listen("ce-rm-owner");
            Listener bystanderEvents = listen("ce-rm-bystander");
            Listener removedEvents = listen("ce-rm-removed");
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            owner.document("""
                            mutation { removeChatRoomMember(input: { chatRoomId: %s, userId: %d }) { __typename } }
                            """.formatted(roomId, removedId))
                    .execute()
                    .path("removeChatRoomMember.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveChatRoomMemberResponse");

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
            String roomId = createGroupChat(owner, leaverId);

            Listener ownerEvents = listen("ce-leave-owner");
            Listener leaverPhone = listen("ce-leave-leaver");
            Listener leaverLaptop = listen("ce-leave-leaver");
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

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

            Listener adminEvents = listen("ce-sync-admin");
            Listener joinerEvents = listen("ce-sync-joiner");
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            admin.document("""
                            mutation {
                              addGroupMember(input: { groupId: %d, recipient: { userId: %d } }) { __typename }
                            }
                            """.formatted(groupId, joinerId))
                    .execute()
                    .path("addGroupMember.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGroupMemberResponse");

            GraphQlTester.Response adminAdded = adminEvents.next();
            String roomId = adminAdded
                    .path("chatEvents.chatRoomId")
                    .entity(String.class)
                    .get();
            String joinerMemberId =
                    adminAdded.path("chatEvents.member.id").entity(String.class).get();
            assertAddedEvent(adminAdded, roomId, joinerMemberId, joinerId, "ce-sync-joiner");
            assertAddedEvent(joinerEvents.next(), roomId, joinerMemberId, joinerId, "ce-sync-joiner");
            adminEvents.next();
            joinerEvents.next();

            admin.document("""
                            mutation {
                              removeGroupMember(input: { groupId: %d, userId: %d }) { __typename }
                            }
                            """.formatted(groupId, joinerId))
                    .execute()
                    .path("removeGroupMember.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveGroupMemberResponse");

            assertRemovedEventForRemainingMember(adminEvents.next(), roomId, joinerId);
            assertMemberLeftMessage(adminEvents.next(), joinerId);
            assertRemovedEventForThePersonRemoved(joinerEvents.next(), roomId, joinerId);
            joinerEvents.assertSilent();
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
        Listener listener = new Listener(new LinkedBlockingQueue<>(), new AtomicReference<>());
        subscriptions.add(authenticatedWsTester(keycloakSub)
                .document(CHAT_EVENTS)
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
