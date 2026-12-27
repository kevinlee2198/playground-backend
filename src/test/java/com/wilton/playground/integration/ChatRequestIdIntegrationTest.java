package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.StringUtils;

class ChatRequestIdIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String REFUSED = "RefusedError";

    @MockitoSpyBean
    private ChatEventPublisher chatEventPublisher;

    private final UUID requestId = UUID.randomUUID();

    private Account sender;
    private Account friend;

    @BeforeEach
    void twoFriends() {
        sender = account("cri-sender");
        friend = account("cri-friend");
        makeMutualFollows(sender.tester(), sender.id(), friend.tester(), friend.id());
    }

    @Test
    void aMessageSentAgain_isThereOnce_andSendsOneEvent() {
        String chat = createdGroup();
        String first = sentMessage(sender, send(chat, "Hi"));
        Object lastMessageDate = lastMessageDate(chat);

        String again = sentMessage(sender, send(chat, "Hi"));

        assertThat(again).isEqualTo(first);
        assertThat(messagesIn(chat)).containsExactly(first);
        assertThat(lastMessageDate(chat)).isEqualTo(lastMessageDate);
        verify(chatEventPublisher, times(1)).publish(any(ChatMessageSentEvent.class));
    }

    @Test
    void aMessageSentAgain_afterTheFollowEnded_isAnswered_whileANewOneIsRefused() {
        String direct = roomOf(sender, "createDirectMessage(input: { userId: %d })".formatted(friend.id()));
        String first = sentMessage(sender, send(direct, "Hi"));
        assertThat(typename(friend, "unfollowUser(input: { userId: %d })".formatted(sender.id())))
                .isEqualTo("UnfollowUserResponse");

        assertThat(sentMessage(sender, send(direct, "Hi"))).isEqualTo(first);
        assertThat(typename(sender, send(direct, "Hello?", UUID.randomUUID()))).isEqualTo(REFUSED);
    }

    @Test
    void aMessageSentAgain_bySomebodyWhoHasLeftTheChat_isRefused() {
        String chat = createdGroup();
        sentMessage(friend, send(chat, "Hi"));
        assertThat(typename(friend, "leaveChatRoom(input: { chatRoomId: %s })".formatted(chat)))
                .isEqualTo("LeaveChatRoomResponse");

        assertThat(typename(friend, send(chat, "Hi"))).isEqualTo(REFUSED);
    }

    @Test
    void theSameIdOfTwoPeople_areTwoMessages() {
        String chat = createdGroup();

        String mine = sentMessage(sender, send(chat, "Mine"));
        String theirs = sentMessage(friend, send(chat, "Theirs"));

        assertThat(messagesIn(chat)).containsExactlyInAnyOrder(mine, theirs).doesNotHaveDuplicates();
    }

    @Test
    void theSameIdInAnotherChat_isABadRequest_andSendsNothing() {
        String chat = createdGroup();
        String otherChat = createdGroup();
        String first = sentMessage(sender, send(chat, "Hi"));

        GraphQlResponse answer = sender.tester()
                .document("mutation { " + send(otherChat, "Hi") + " { __typename } }")
                .execute()
                .returnResponse();

        assertThat(answer.getErrors()).hasSize(1);
        assertThat(answer.getErrors().getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
        assertThat(messagesIn(chat)).containsExactly(first);
        assertThat(messagesIn(otherChat)).isEmpty();
        verify(chatEventPublisher, times(1)).publish(any(ChatMessageSentEvent.class));
    }

    @Test
    void messagesWithoutAnId_areEachSent() {
        String chat = createdGroup();
        String withoutId =
                "sendChatMessage(input: { textMessage: { chatRoomId: %s, content: \"Hi\" } })".formatted(chat);

        sentMessage(sender, withoutId);
        sentMessage(sender, withoutId);

        assertThat(messagesIn(chat)).hasSize(2);
    }

    @Test
    void aMessageSentTwiceAtOnce_isOneMessage_andBothAreAnsweredWithIt() throws Exception {
        String chat = createdGroup();

        List<String> answers = twiceAtOnce("chat_message", () -> sentMessage(sender, send(chat, "Hi")));

        assertThat(messagesIn(chat))
                .hasSize(1)
                .isEqualTo(answers.stream().distinct().toList());
        verify(chatEventPublisher, times(1)).publish(any(ChatMessageSentEvent.class));
    }

    @Test
    void aGroupChatCreatedAgain_isTheSameChat_alsoAfterTheFollowEnded() {
        String first = roomOf(sender, createGroup());
        assertThat(typename(friend, "unfollowUser(input: { userId: %d })".formatted(sender.id())))
                .isEqualTo("UnfollowUserResponse");
        clearInvocations(chatEventPublisher);

        assertThat(roomOf(sender, createGroup())).isEqualTo(first);

        assertThat(chats()).containsExactly(first);
        assertThat(jdbcTemplate.queryForList("select user_id from chat_room_member", Long.class))
                .containsExactlyInAnyOrder(sender.id(), friend.id());
        verify(chatEventPublisher, never()).publish(any());
    }

    @Test
    void aGroupChatCreatedAgain_byItsCreatorWhoHasLeft_isRefused() {
        String chat = roomOf(sender, createGroup());
        assertThat(typename(
                        sender,
                        "updateChatRoomMemberRole(input: { chatRoomId: %s, userId: %d, role: OWNER })"
                                .formatted(chat, friend.id())))
                .isEqualTo("UpdateChatRoomMemberRoleResponse");
        assertThat(typename(sender, "leaveChatRoom(input: { chatRoomId: %s })".formatted(chat)))
                .isEqualTo("LeaveChatRoomResponse");

        assertThat(typename(sender, createGroup())).isEqualTo(REFUSED);
        assertThat(chats()).containsExactly(chat);
    }

    @Test
    void theSameIdOfTwoPeople_areTwoGroupChats() {
        String mine = roomOf(sender, createGroup());
        String theirs = roomOf(
                friend,
                "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: [%d] })"
                        .formatted(requestId, sender.id()));

        assertThat(chats()).containsExactlyInAnyOrder(mine, theirs).doesNotHaveDuplicates();
    }

    @Test
    void aGroupChatCreatedTwiceAtOnce_isOneChat_andBothAreAnsweredWithIt() throws Exception {
        List<String> answers = twiceAtOnce("chat_room", () -> roomOf(sender, createGroup()));

        assertThat(chats()).hasSize(1).isEqualTo(answers.stream().distinct().toList());
    }

    private List<String> twiceAtOnce(String table, Callable<String> call) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "Inserts into " + table,
                        () -> jdbcTemplate.execute("lock table " + table + " in share row exclusive mode"))) {
            gate.hold();
            Future<String> first = pool.submit(call);
            Future<String> second = pool.submit(call);
            gate.awaitWaitersOn("insert into " + table, 2);
            gate.release();
            return List.of(first.get(WAITER_SECONDS, TimeUnit.SECONDS), second.get(WAITER_SECONDS, TimeUnit.SECONDS));
        }
    }

    private String createdGroup() {
        return roomOf(sender, "createGroupChat(input: { name: \"Weekend\", userIds: [%d] })".formatted(friend.id()));
    }

    private String createGroup() {
        return "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: [%d] })"
                .formatted(requestId, friend.id());
    }

    private String send(String chat, String content) {
        return send(chat, content, requestId);
    }

    private static String send(String chat, String content, UUID requestId) {
        return "sendChatMessage(input: { textMessage: { requestId: \"%s\", chatRoomId: %s, content: \"%s\" } })"
                .formatted(requestId, chat, content);
    }

    private static String sentMessage(Account caller, String call) {
        Map<String, Object> sent = mutation(caller, call, "... on SendChatMessageResponse { chatMessage { id } }");
        assertThat(sent.get("__typename")).isEqualTo("SendChatMessageResponse");
        return (String) ((Map<?, ?>) sent.get("chatMessage")).get("id");
    }

    private static String roomOf(Account caller, String call) {
        String response = StringUtils.capitalize(call.substring(0, call.indexOf('('))) + "Response";
        Map<String, Object> created = mutation(caller, call, "... on " + response + " { chatRoom { id } }");
        assertThat(created.get("__typename")).isEqualTo(response);
        return (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
    }

    private static String typename(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private List<String> messagesIn(String chat) {
        return jdbcTemplate.queryForList(
                "select id::text from chat_message where room_id = ?", String.class, Long.valueOf(chat));
    }

    private Object lastMessageDate(String chat) {
        return jdbcTemplate.queryForObject(
                "select last_message_date from chat_room where id = ?", Object.class, Long.valueOf(chat));
    }

    private List<String> chats() {
        return jdbcTemplate.queryForList("select id::text from chat_room", String.class);
    }
}
