package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.FollowService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class ChatMemberRacesIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String REFUSED = "RefusedError";
    private static final String ROLE_CHANGED = "UpdateChatRoomMemberRoleResponse";

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private ChatRoomRepository chatRoomRepository;

    @Autowired
    private FollowService followService;

    private Account owner;
    private Account admin;
    private Account member;
    private Account newcomer;
    private Long room;

    @BeforeEach
    void aGroupChat() {
        owner = account("cmr-owner");
        admin = account("cmr-admin");
        member = account("cmr-member");
        newcomer = account("cmr-newcomer");
        followEachOther(owner, admin);
        followEachOther(owner, member);
        followEachOther(admin, newcomer);
        Map<String, Object> created = mutation(
                owner,
                "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: [%d, %d] })"
                        .formatted(UUID.randomUUID(), admin.id(), member.id()),
                "... on CreateGroupChatResponse { chatRoom { id } }");
        room = Long.valueOf((String) ((Map<?, ?>) created.get("chatRoom")).get("id"));
        assertThat(typename(owner, changeRole(admin, ChatRoomRole.ADMIN))).isEqualTo(ROLE_CHANGED);
    }

    private enum LosesTheRight {
        DEMOTED,
        REMOVED
    }

    @ParameterizedTest
    @EnumSource(LosesTheRight.class)
    void anAdminWhoLosesTheRightWhileTheirAddingWaits_isRefused(LosesTheRight how) throws Exception {
        String answer = behind(() -> lose(how), admin, add(newcomer));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(roles()).doesNotContainKey(newcomer.id());
    }

    @ParameterizedTest
    @EnumSource(LosesTheRight.class)
    void anAdminWhoLosesTheRightWhileTheirRemovingWaits_isRefused(LosesTheRight how) throws Exception {
        String answer = behind(() -> lose(how), admin, remove(member));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(roles()).containsEntry(member.id(), "MEMBER");
    }

    @Test
    void anAdminWhoseRoleStays_addsAndRemovesAfterWaiting() throws Exception {
        Runnable changeSomebodyElse = () -> ownerGives(member, ChatRoomRole.MEMBER);

        assertThat(behind(changeSomebodyElse, admin, add(newcomer))).isEqualTo("AddChatRoomMembersResponse");
        assertThat(behind(changeSomebodyElse, admin, remove(member))).isEqualTo("RemoveChatRoomMemberResponse");
    }

    @Test
    void somebodyWhoBlocksWhileTheirAddingWaits_isNotAdded() throws Exception {
        String answer = behind(() -> followService.blockUser(admin.id(), principal(newcomer)), admin, add(newcomer));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(roles()).doesNotContainKey(newcomer.id());
    }

    @Test
    void oneOfSeveralWhoBlocksWhileTheirAddingWaits_isNotAdded_andNeitherAreTheOthers() throws Exception {
        Account another = account("cmr-another");
        followEachOther(admin, another);

        String answer =
                behind(() -> followService.blockUser(admin.id(), principal(newcomer)), admin, add(another, newcomer));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(roles()).doesNotContainKeys(newcomer.id(), another.id());
    }

    @Test
    void anAdminDemotedWhileLeaving_leaves() throws Exception {
        assertThat(behind(() -> lose(LosesTheRight.DEMOTED), admin, leave())).isEqualTo("LeaveChatRoomResponse");

        assertThat(roles()).doesNotContainKey(admin.id());
    }

    @Test
    void twoTransfersAtOnce_leaveOneOwner() throws Exception {
        List<String> answers;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager, jdbcTemplate, "The owner's row", () -> lockMemberRow(owner))) {
            answers = gate.runInQueueOrder(
                    () -> typename(owner, changeRole(admin, ChatRoomRole.OWNER)),
                    () -> typename(owner, changeRole(member, ChatRoomRole.OWNER)));
        }

        assertThat(answers).containsExactly(ROLE_CHANGED, REFUSED);
        assertThat(roles()).isEqualTo(Map.of(owner.id(), "MEMBER", admin.id(), "OWNER", member.id(), "MEMBER"));
    }

    @Test
    void aRoleChangeThatWaitsForAnotherOfTheSamePerson_isNotLost() throws Exception {
        String answer =
                behind(() -> ownerGives(member, ChatRoomRole.ADMIN), owner, changeRole(member, ChatRoomRole.MEMBER));

        assertThat(answer).isEqualTo(ROLE_CHANGED);
        assertThat(roles()).containsEntry(member.id(), "MEMBER");
    }

    @ParameterizedTest
    @EnumSource(ChatRoomRole.class)
    void aRoleForSomebodyWhoIsJustLeaving_isRefused(ChatRoomRole role) throws Exception {
        String answer =
                behind(() -> chatRoomService.leaveChatRoom(room, principal(admin)), owner, changeRole(admin, role));

        assertThat(answer).isEqualTo(REFUSED);
        assertThat(roles()).isEqualTo(Map.of(owner.id(), "OWNER", member.id(), "MEMBER"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"add", "remove", "changeRole", "leave"})
    void aStranger_neverWaitsForTheRoom(String what) throws Exception {
        Account stranger = account("cmr-stranger");
        followEachOther(stranger, newcomer);
        String call =
                switch (what) {
                    case "add" -> add(newcomer);
                    case "remove" -> remove(member);
                    case "changeRole" -> changeRole(member, ChatRoomRole.ADMIN);
                    default -> leave();
                };

        assertThat(whileTheRoomIsHeld(stranger, call)).isEqualTo(REFUSED);
    }

    @Test
    void deletingSomebodysMessage_neverWaitsForTheRoom() throws Exception {
        Map<String, Object> sent = mutation(
                member,
                "sendChatMessage(input: { textMessage: { requestId: \"%s\", chatRoomId: %d, content: \"Hi\" } })"
                        .formatted(UUID.randomUUID(), room),
                "... on SendChatMessageResponse { chatMessage { id } }");
        Object message = ((Map<?, ?>) sent.get("chatMessage")).get("id");

        assertThat(whileTheRoomIsHeld(admin, "deleteChatMessage(input: { id: %s })".formatted(message)))
                .isEqualTo("DeleteChatMessageResponse");
    }

    private void lose(LosesTheRight how) {
        switch (how) {
            case DEMOTED -> ownerGives(admin, ChatRoomRole.MEMBER);
            case REMOVED -> chatRoomService.removeChatRoomMember(room, admin.id(), principal(owner));
        }
    }

    private void ownerGives(Account person, ChatRoomRole role) {
        chatRoomService.updateChatRoomMemberRole(room, person.id(), role, principal(owner));
    }

    private static PlaygroundPrincipal principal(Account person) {
        return ArchiveRaceSupport.principal(new Caller(person.tester(), person.id(), "cmr"));
    }

    private String behind(Runnable change, Account caller, String call) throws Exception {
        return waiterBehind(
                "Chat room " + room,
                () -> {
                    chatRoomRepository.lock(room);
                    change.run();
                },
                () -> typename(caller, call));
    }

    private String whileTheRoomIsHeld(Account caller, String call) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager, jdbcTemplate, "Chat room " + room, () -> chatRoomRepository.lock(room))) {
            gate.hold();
            return ArchiveRaceSupport.withoutWaiting(pool.submit(() -> typename(caller, call)), call);
        }
    }

    private void lockMemberRow(Account person) {
        jdbcTemplate.queryForObject(
                "select id from chat_room_member where chat_room_id = ? and user_id = ? for update",
                Long.class,
                room,
                person.id());
    }

    private Map<Long, String> roles() {
        return jdbcTemplate
                .queryForList("select user_id, role from chat_room_member where chat_room_id = ?", room)
                .stream()
                .collect(Collectors.toMap(row -> (Long) row.get("user_id"), row -> (String) row.get("role")));
    }

    private void followEachOther(Account one, Account two) {
        makeMutualFollows(one.tester(), one.id(), two.tester(), two.id());
    }

    private static String typename(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private String add(Account... people) {
        return "addChatRoomMembers(input: { chatRoomId: %d, userIds: %s })"
                .formatted(room, Stream.of(people).map(Account::id).toList());
    }

    private String remove(Account person) {
        return "removeChatRoomMember(input: { chatRoomId: %d, userId: %d })".formatted(room, person.id());
    }

    private String changeRole(Account person, ChatRoomRole role) {
        return "updateChatRoomMemberRole(input: { chatRoomId: %d, userId: %d, role: %s })"
                .formatted(room, person.id(), role);
    }

    private String leave() {
        return "leaveChatRoom(input: { chatRoomId: %d })".formatted(room);
    }
}
