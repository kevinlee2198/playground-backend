package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.user.service.FollowService;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class WhoMayBePutInAChatIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String REFUSED = "RefusedError";

    private enum Way {
        DIRECT_CHAT("CreateDirectMessageResponse"),
        NEW_GROUP("CreateGroupChatResponse"),
        ADD_TO_GROUP("AddChatRoomMemberResponse"),
        ADD_WITH_A_FRIEND("AddChatRoomMembersResponse");

        private final String success;

        Way(String success) {
            this.success = success;
        }
    }

    private static final Set<Way> INTO_THE_EXISTING_ROOM = Set.of(Way.ADD_TO_GROUP, Way.ADD_WITH_A_FRIEND);

    private enum Relation {
        MUTUAL_FOLLOW,
        MUTUAL_FOLLOW_OF_A_PRIVATE_ACCOUNT,
        ONLY_THE_CHOOSER_FOLLOWS,
        ONLY_THE_OTHER_FOLLOWS,
        NEITHER_FOLLOWS,
        FOLLOW_REQUEST_PENDING,
        BLOCKED_BY_THE_CHOOSER,
        BLOCKED_THE_CHOOSER
    }

    @Autowired
    private FollowService followService;

    private Account chooser;
    private Account friend;
    private Account secondFriend;
    private Account other;

    @BeforeEach
    void aChooserWithTwoFriends() {
        chooser = account("wmc-chooser");
        friend = account("wmc-friend");
        secondFriend = account("wmc-second-friend");
        other = account("wmc-other");
        followEachOther(chooser, friend);
        followEachOther(chooser, secondFriend);
    }

    static Stream<Arguments> everyWayAndRelation() {
        return Stream.of(Way.values())
                .flatMap(way -> Stream.of(Relation.values())
                        .map(relation -> Arguments.of(way, relation, expectedAnswer(way, relation))));
    }

    private static String expectedAnswer(Way way, Relation relation) {
        return switch (relation) {
            case MUTUAL_FOLLOW, MUTUAL_FOLLOW_OF_A_PRIVATE_ACCOUNT -> way.success;
            default -> REFUSED;
        };
    }

    @ParameterizedTest
    @MethodSource("everyWayAndRelation")
    void onlyPeopleWhoFollowEachOther_canBePutInAChat(Way way, Relation relation, String expected) {
        String existingRoom = createGroup(friend);
        relate(relation);
        boolean allowed = expected.equals(way.success);

        String answer = typename(chooser, call(way, existingRoom, other));

        assertThat(answer).isEqualTo(expected);
        assertThat(roomsOf(other)).isEqualTo(allowed ? 1 : 0);
        assertThat(roomsOf(secondFriend)).isEqualTo(allowed && way == Way.ADD_WITH_A_FRIEND ? 1 : 0);
        assertThat(allRooms()).isEqualTo(allowed && !INTO_THE_EXISTING_ROOM.contains(way) ? 2 : 1);
    }

    @ParameterizedTest
    @EnumSource(
            value = Way.class,
            names = {"DIRECT_CHAT", "ADD_TO_GROUP", "ADD_WITH_A_FRIEND"})
    void someoneAlreadyInTheChat_isAnsweredWithIt_evenAfterTheFollowEnded(Way way) {
        followEachOther(chooser, other);
        String existingRoom = createGroup(friend);
        assertThat(typename(chooser, call(way, existingRoom, other))).isEqualTo(way.success);
        assertThat(typename(other, "unfollowUser(input: { userId: %s })".formatted(chooser.id())))
                .isEqualTo("UnfollowUserResponse");

        assertThat(typename(chooser, call(way, existingRoom, other))).isEqualTo(way.success);
        assertThat(roomsOf(other)).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void someoneWhoDoesNotExist_isAnsweredLikeAStranger(Way way) {
        String existingRoom = createGroup(friend);

        assertThat(typename(chooser, call(way, existingRoom, new Account(null, nativeId()))))
                .isEqualTo(REFUSED);
        assertThat(allRooms()).isEqualTo(1);
        assertThat(roomsOf(secondFriend)).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aDirectChatWithOneself_isRefused(boolean hasAnotherDirectChat) {
        if (hasAnotherDirectChat) {
            openDirectChat(chooser, friend);
        }

        assertThat(typename(chooser, call(Way.DIRECT_CHAT, null, chooser))).isEqualTo(REFUSED);
        assertThat(allRooms()).isEqualTo(hasAnotherDirectChat ? 1 : 0);
    }

    @Test
    void twoPeopleWhoOpenTheirFirstDirectChatAtOnce_areInTheSameChat() throws Exception {
        List<String> chats;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "Person " + friend.id(),
                () -> jdbcTemplate.queryForObject(
                        "select id from playground_user where id = ? for update", Long.class, friend.id()))) {
            chats = gate.runInQueueOrder(() -> openDirectChat(chooser, friend), () -> openDirectChat(friend, chooser));
        }

        assertThat(chats.get(1)).isEqualTo(chats.get(0));
        assertThat(allRooms()).isEqualTo(1);
    }

    @Test
    void aFirstDirectChat_thatWaitsForABlock_isRefused() throws Exception {
        String answer = waiterBehind(
                "block",
                () -> followService.blockUser(chooser.id(), friend.principal()),
                () -> typename(chooser, call(Way.DIRECT_CHAT, null, friend)));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(allRooms()).isZero();
    }

    @Test
    void aNewGroup_holdsTheCreatorAndEachChosenPersonOnce() {
        String roomId = createGroup(friend, friend, chooser);

        assertThat(membersOf(roomId)).containsExactlyInAnyOrder(chooser.id(), friend.id());
    }

    @Test
    void aNewGroup_withNobodyButTheCreator_isRefused() {
        assertThat(typename(chooser, createGroupCall(chooser))).isEqualTo(REFUSED);
        assertThat(allRooms()).isZero();
    }

    @ParameterizedTest
    @EnumSource(Relation.class)
    void theRoomOfAGroup_takesItsMembers_whoeverFollowsWhom(Relation relation) {
        Map<String, Object> created = mutation(
                chooser,
                "createGroup(input: { name: \"Regulars\", timezone: \"America/New_York\" })",
                "... on CreateGroupResponse { group { id } }");
        Object groupId = ((Map<?, ?>) created.get("group")).get("id");
        relate(relation);

        assertThat(typename(
                        chooser,
                        "addGroupMember(input: { groupId: %s, recipient: { userId: %s } })"
                                .formatted(groupId, other.id())))
                .isEqualTo("AddGroupMemberResponse");

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(roomsOf(other)).isEqualTo(1));
    }

    private void relate(Relation relation) {
        switch (relation) {
            case MUTUAL_FOLLOW -> followEachOther(chooser, other);
            case MUTUAL_FOLLOW_OF_A_PRIVATE_ACCOUNT -> {
                requestToFollowAPrivateAccount();
                assertThat(approve(other, requestId(chooser.id(), other.id())).get("__typename"))
                        .isEqualTo("ApproveFollowRequestResponse");
            }
            case ONLY_THE_CHOOSER_FOLLOWS -> assertThat(follow(chooser, other)).isEqualTo("FollowUserResponse");
            case ONLY_THE_OTHER_FOLLOWS -> assertThat(follow(other, chooser)).isEqualTo("FollowUserResponse");
            case NEITHER_FOLLOWS -> {}
            case FOLLOW_REQUEST_PENDING -> requestToFollowAPrivateAccount();
            case BLOCKED_BY_THE_CHOOSER -> {
                followEachOther(chooser, other);
                assertThat(block(chooser, other)).isEqualTo("BlockUserResponse");
            }
            case BLOCKED_THE_CHOOSER -> {
                followEachOther(chooser, other);
                assertThat(block(other, chooser)).isEqualTo("BlockUserResponse");
            }
        }
    }

    private void requestToFollowAPrivateAccount() {
        setVisibility(other, "PRIVATE");
        follow(other, chooser);
        follow(chooser, other);
        assertThat(requests(chooser.id(), other.id())).isEqualTo(1);
    }

    private void followEachOther(Account one, Account two) {
        follow(one, two);
        follow(two, one);
        assertThat(follows(one.id(), two.id()) + follows(two.id(), one.id())).isEqualTo(2);
    }

    private String call(Way way, String existingRoom, Account person) {
        return switch (way) {
            case DIRECT_CHAT -> "createDirectMessage(input: { userId: %s })".formatted(person.id());
            case NEW_GROUP -> createGroupCall(friend, person);
            case ADD_TO_GROUP ->
                "addChatRoomMember(input: { chatRoomId: %s, userId: %s })".formatted(existingRoom, person.id());
            case ADD_WITH_A_FRIEND ->
                "addChatRoomMembers(input: { chatRoomId: %s, userIds: [%s, %s] })"
                        .formatted(existingRoom, secondFriend.id(), person.id());
        };
    }

    private static String createGroupCall(Account... people) {
        List<Long> ids = Stream.of(people).map(Account::id).toList();
        return "createGroupChat(input: { name: \"Weekend\", userIds: %s })".formatted(ids);
    }

    private String createGroup(Account... people) {
        Map<String, Object> created =
                mutation(chooser, createGroupCall(people), "... on CreateGroupChatResponse { chatRoom { id } }");
        assertThat(created.get("__typename")).isEqualTo("CreateGroupChatResponse");
        return (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
    }

    private String openDirectChat(Account opener, Account person) {
        Map<String, Object> opened = mutation(
                opener, call(Way.DIRECT_CHAT, null, person), "... on CreateDirectMessageResponse { chatRoom { id } }");
        return (String) ((Map<?, ?>) opened.get("chatRoom")).get("id");
    }

    private static String typename(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private int roomsOf(Account person) {
        return jdbcTemplate.queryForObject(
                "select count(*) from chat_room_member where user_id = ?", Integer.class, person.id());
    }

    private int allRooms() {
        return jdbcTemplate.queryForObject("select count(*) from chat_room", Integer.class);
    }

    private List<Long> membersOf(String roomId) {
        return jdbcTemplate.queryForList(
                "select user_id from chat_room_member where chat_room_id = ?", Long.class, Long.valueOf(roomId));
    }
}
