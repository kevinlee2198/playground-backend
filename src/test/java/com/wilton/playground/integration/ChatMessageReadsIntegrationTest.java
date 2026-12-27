package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import dev.cerbos.api.v1.engine.Engine.PlanResourcesFilter.Expression;
import dev.cerbos.api.v1.engine.Engine.PlanResourcesFilter.Expression.Operand;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Collectors;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import reactor.core.Disposable;
import reactor.core.Disposables;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

class ChatMessageReadsIntegrationTest extends AbstractIntegrationTest {

    @MockitoSpyBean
    private PermissionService permissionService;

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void lastMessage_isTheNewestLine_joinedIncluded_nullInAnEmptyRoom() {
        Caller sam = caller("reads-sam");
        Caller kim = friendOf(sam, "reads-kim");
        Caller lee = friendOf(sam, "reads-lee");
        Long empty = createRoom(sam, kim);
        Long written = createRoom(sam, kim);
        sendText(sam, written, null);
        Long newest = sendText(kim, written, null);
        Long joined = createRoom(sam, kim);
        sendText(sam, joined, null);
        chatRoomService.addChatRoomMembers(joined, Set.of(lee.id()), ArchiveRaceSupport.principal(sam));
        Long sameDate = createRoom(sam, kim);
        Long lower = sendText(sam, sameDate, null);
        Long higher = sendText(sam, sameDate, null);
        setSameDate(lower, higher);
        Long sameDateStoredTheOtherWay = createRoom(sam, kim);
        Long otherLower = sendText(sam, sameDateStoredTheOtherWay, null);
        Long otherHigher = sendText(sam, sameDateStoredTheOtherWay, null);
        setSameDate(otherHigher, otherLower);

        Map<Long, Line> lastMessages = lastMessages(kim);

        assertThat(lastMessages)
                .hasSize(5)
                .containsEntry(empty, null)
                .containsEntry(written, new Line(newest, "TextChatMessage"))
                .containsEntry(sameDate, new Line(higher, "TextChatMessage"))
                .containsEntry(sameDateStoredTheOtherWay, new Line(otherHigher, "TextChatMessage"));
        assertThat(lastMessages.get(joined).type()).isEqualTo("MemberJoinedChatMessage");
    }

    @Test
    void lastMessage_ofTwentyRooms_isOneStatement_andNoPolicyCall() {
        Caller sam = caller("reads-sam");
        Caller kim = friendOf(sam, "reads-kim");
        for (int i = 0; i < 20; i++) {
            sendText(sam, createRoom(sam, kim), null);
        }
        Cost withoutLastMessage = costOf(() -> chatRooms(kim, "id"));

        Cost withLastMessage = costOf(() -> assertThat(chatRooms(kim, "id lastMessage { id }"))
                .hasSize(20)
                .allSatisfy(room -> assertThat(room.lastMessage()).isNotNull()));

        assertThat(withLastMessage)
                .isEqualTo(new Cost(withoutLastMessage.statements() + 1, withoutLastMessage.policyCalls()));
    }

    @Test
    void replyTo_ofAPage_isOneStatement_noneWithoutAReply_andNoPolicyCall() {
        Caller sam = caller("reads-sam");
        Caller kim = friendOf(sam, "reads-kim");
        Long room = createRoom(sam, kim);
        Long first = sendText(sam, room, null);
        Long second = sendText(sam, room, null);
        String replyTo = "id ... on TextChatMessage { replyTo { id } }";
        Cost withoutTheField = costOf(() -> messages(kim, room, "id"));

        assertThat(costOf(() -> messages(kim, room, replyTo))).isEqualTo(withoutTheField);

        sendText(sam, room, first);
        sendText(sam, room, second);
        assertThat(costOf(() -> messages(kim, room, replyTo)))
                .isEqualTo(new Cost(withoutTheField.statements() + 1, withoutTheField.policyCalls()));
    }

    @Test
    void replyTo_andAnEventsMessage_areReadByMembers_andNobodyElse() {
        List<String> roles =
                Arrays.stream(ChatRoomRole.values()).map(ChatRoomRole::name).toList();
        Map<String, Caller> people = new LinkedHashMap<>();
        Caller owner = caller("reads-owner");
        for (String role : roles) {
            people.put(role, role.equals("OWNER") ? owner : friendOf(owner, "reads-" + role));
        }
        Caller removedAuthor = friendOf(owner, "reads-removed-author");
        Caller stranger = friendOf(owner, "reads-stranger");
        Long room = createRoom(owner, people.get("ADMIN"), people.get("MEMBER"), removedAuthor);
        Long roomOfEveryone = createRoom(owner, people.get("ADMIN"), people.get("MEMBER"), removedAuthor, stranger);
        people.put("removed author", removedAuthor);
        people.put("stranger", stranger);
        chatRoomService.updateChatRoomMemberRole(
                room, people.get("ADMIN").id(), ChatRoomRole.ADMIN, ArchiveRaceSupport.principal(owner));
        Long message = sendText(removedAuthor, room, null);
        chatRoomService.removeChatRoomMember(room, removedAuthor.id(), ArchiveRaceSupport.principal(owner));
        Long reply = sendText(owner, roomOfEveryone, null);
        jdbcTemplate.update("UPDATE chat_message SET reply_to_id = ? WHERE id = ?", message, reply);

        Map<String, Boolean> byThePolicy = new LinkedHashMap<>();
        Map<String, Boolean> asReplyTo = new LinkedHashMap<>();
        Map<String, Boolean> asAnEventsMessage = new LinkedHashMap<>();
        people.forEach((who, person) -> {
            byThePolicy.put(who, policyLetsRead(person, message, room, removedAuthor));
            asReplyTo.put(
                    who,
                    messages(person, roomOfEveryone, "id ... on TextChatMessage { replyTo { id } }")
                                    .getFirst()
                                    .get("replyTo")
                            != null);
            asAnEventsMessage.put(
                    who,
                    chatMessageService
                            .findMessagesWhereMember(Set.of(message), person.id())
                            .containsKey(message));
        });

        assertThat(asReplyTo).isEqualTo(byThePolicy);
        assertThat(asAnEventsMessage).isEqualTo(byThePolicy);
        assertThat(byThePolicy)
                .isEqualTo(people.keySet().stream().collect(Collectors.toMap(who -> who, roles::contains)));
    }

    @Test
    void theReadRuleOfThePolicy_isMembershipAlone_asInTheStatement() {
        PermissionPrincipal whoBlockedSomebody = PermissionPrincipal.builder()
                .id("42")
                .roles(Set.of("user"))
                .attributes(Map.of(
                        "blocked_user_ids", PermissionAttribute.listValue(PermissionAttribute.stringValue("43"))))
                .build();

        assertThat(permissionService
                        .planResources(whoBlockedSomebody, "chat-message", "read")
                        .getCondition())
                .contains(Operand.newBuilder()
                        .setExpression(Expression.newBuilder()
                                .setOperator("in")
                                .addOperands(Operand.newBuilder()
                                        .setValue(Value.newBuilder().setStringValue("42")))
                                .addOperands(
                                        Operand.newBuilder().setVariable("request.resource.attr.chat_room_member_ids")))
                        .build());
    }

    @Test
    void oneText_costsAtMostTenStatementsPerDevice_andNoPolicyCall() {
        Caller sam = caller("reads-sam");
        Caller kim = friendOf(sam, "reads-kim");
        Long room = createRoom(sam, kim);
        Long first = sendText(sam, room, null);
        String shownInTheChat = """
                chatRoomId
                chatRoom {
                  id isRead lastMessageDate
                  lastMessage { createdDate ... on UserChatMessage { user { id displayName } deletedDate } }
                  members(first: 10) { edges { node { user { id displayName } } } }
                }
                chatMessage {
                  id createdDate
                  ... on UserChatMessage {
                    user { id firstName lastName displayName } updatedDate deletedDate
                    replyTo { id deletedDate user { displayName } ... on TextChatMessage { content } }
                  }
                  ... on TextChatMessage { content }
                }
                """;

        Cost ofAText = costOfFourMoreDevices(shownInTheChat, kim, () -> sendText(sam, room, null));
        Cost ofAReply = costOfFourMoreDevices(shownInTheChat, kim, () -> sendText(sam, room, first));
        Cost onAnotherPage = costOfFourMoreDevices("unreadChatRoomCount", kim, () -> sendText(sam, room, null));

        assertThat(ofAText.statements()).isPositive().isLessThanOrEqualTo(4 * 10);
        assertThat(ofAText.policyCalls()).isZero();
        assertThat(ofAReply).isEqualTo(new Cost(ofAText.statements() + 4, 0));
        assertThat(onAnotherPage).isEqualTo(new Cost(4, 0));
    }

    private Cost costOfFourMoreDevices(String selection, Caller viewer, Runnable change) {
        Cost ofOne = costWithDevices(1, selection, viewer, change);
        Cost ofFive = costWithDevices(5, selection, viewer, change);
        return new Cost(ofFive.statements() - ofOne.statements(), ofFive.policyCalls() - ofOne.policyCalls());
    }

    private Cost costWithDevices(int count, String selection, Caller viewer, Runnable change) {
        Disposable.Composite subscriptions = Disposables.composite();
        try {
            List<BlockingQueue<GraphQlTester.Response>> devices = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                BlockingQueue<GraphQlTester.Response> events = new LinkedBlockingQueue<>();
                subscriptions.add(authenticatedWsTester(viewer.sub())
                        .document("subscription { chatEvents { ... on ChatMessageEvent { %s } } }".formatted(selection))
                        .executeSubscription()
                        .toFlux()
                        .subscribe(events::add));
                devices.add(events);
            }
            devices.forEach(ChatMessageReadsIntegrationTest::awaitNext);
            clearInvocations(permissionService);
            StatementCounter.Statements statements = StatementCounter.statementsOnEveryThread(() -> {
                change.run();
                devices.forEach(ChatMessageReadsIntegrationTest::awaitNext);
                awaitEventPublicationsDrained();
            });
            return new Cost(
                    statements.count(),
                    mockingDetails(permissionService).getInvocations().size());
        } finally {
            subscriptions.dispose();
        }
    }

    private static void awaitNext(BlockingQueue<GraphQlTester.Response> events) {
        Awaitility.await().until(events::poll, Objects::nonNull).errors().verify();
    }

    private boolean policyLetsRead(Caller person, Long message, Long room, Caller author) {
        return SecurityUtil.canUserPerformAction(
                permissionService,
                ArchiveRaceSupport.principal(person),
                "chat-message",
                chatMessageRepository.findById(message).orElseThrow(),
                PlaygroundResourceAction.READ,
                () -> {
                    Map<String, PermissionAttribute> attributes =
                            new HashMap<>(ResourceAttributeEnrichers.messageAuthor(author.id())
                                    .enrich());
                    attributes.putAll(ResourceAttributeEnrichers.chatRoomMemberList(
                                    chatRoomMemberRepository.findByChatRoom_IdIn(Set.of(room)),
                                    member -> member.getUser().getId(),
                                    ChatRoomMember::getRole)
                            .enrich());
                    return attributes;
                });
    }

    private Cost costOf(Runnable call) {
        clearInvocations(permissionService);
        long statements = StatementCounter.preparedStatements(call).count();
        return new Cost(
                statements, mockingDetails(permissionService).getInvocations().size());
    }

    private void setSameDate(Long firstStored, Long lastStored) {
        for (Long message : List.of(firstStored, lastStored)) {
            jdbcTemplate.update(
                    "UPDATE chat_message SET created_date = timestamptz '2026-01-01 12:00Z' WHERE id = ?", message);
        }
    }

    private Caller caller(String sub) {
        var tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }

    private Caller friendOf(Caller friend, String sub) {
        Caller caller = caller(sub);
        makeMutualFollows(friend.tester(), friend.id(), caller.tester(), caller.id());
        return caller;
    }

    private static Long createRoom(Caller owner, Caller... others) {
        String userIds =
                Arrays.stream(others).map(other -> other.id().toString()).collect(Collectors.joining(", "));
        return owner.tester()
                .document("""
                        mutation { createGroupChat(input: { requestId: "%s", name: "Reads", userIds: [%s] }) {
                          ... on CreateGroupChatResponse { chatRoom { id } }
                        } }
                        """.formatted(UUID.randomUUID(), userIds))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(Long.class)
                .get();
    }

    private static Long sendText(Caller sender, Long room, Long replyTo) {
        return sender.tester()
                .document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { requestId: "%s", chatRoomId: %d, content: "Hi", replyToId: %d }
                          }) {
                            ... on SendChatMessageResponse { chatMessage { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), room, replyTo))
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(Long.class)
                .get();
    }

    private static Map<Long, Line> lastMessages(Caller viewer) {
        Map<Long, Line> lastMessages = new HashMap<>();
        chatRooms(viewer, "id lastMessage { id type: __typename }")
                .forEach(room -> lastMessages.put(room.id(), room.lastMessage()));
        return lastMessages;
    }

    private static List<Room> chatRooms(Caller viewer, String fields) {
        return viewer.tester()
                .document("query { chatRooms(first: 20) { edges { node { %s } } } }".formatted(fields))
                .execute()
                .errors()
                .verify()
                .path("chatRooms.edges[*].node")
                .entityList(Room.class)
                .get();
    }

    private static List<Map<String, Object>> messages(Caller viewer, Long room, String fields) {
        return viewer.tester()
                .document("query { chatRoom(id: %d) { chatMessages(last: 20) { edges { node { %s } } } } }"
                        .formatted(room, fields))
                .execute()
                .errors()
                .verify()
                .path("chatRoom.chatMessages.edges[*].node")
                .entityList(AbstractGameRecordingIntegrationTest.MAP)
                .get();
    }

    private record Cost(long statements, long policyCalls) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Room(Long id, Line lastMessage) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Line(Long id, String type) {}
}
