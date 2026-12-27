package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class AddSeveralToAChatIntegrationTest extends AbstractFollowIntegrationTest {

    @MockitoSpyBean
    private PermissionService permissionService;

    @MockitoSpyBean
    private ChatEventPublisher chatEventPublisher;

    private Account owner;
    private Long member;
    private String chat;

    private record Cost(long policyRequests, long roomLocks, long followStatements) {}

    @BeforeEach
    void aGroupChat() {
        owner = account("asc-owner");
        member = friendsOf(owner, 1).getFirst();
        Map<String, Object> created = mutation(
                owner,
                "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: [%d] })"
                        .formatted(UUID.randomUUID(), member),
                "... on CreateGroupChatResponse { chatRoom { id } }");
        chat = (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
        clearInvocations(chatEventPublisher);
    }

    @Test
    void severalPeople_areAdded_andSomebodyAlreadyInTheChatIsNoReasonToRefuse() {
        List<Long> newcomers = friendsOf(owner, 2);
        List<Long> chosen = Stream.concat(newcomers.stream(), Stream.of(member)).toList();

        assertThat(add(chosen)).containsExactlyInAnyOrderElementsOf(chosen);

        assertThat(membersOfTheChat())
                .containsExactlyInAnyOrder(owner.id(), member, newcomers.get(0), newcomers.get(1));
        assertThat(peopleAnnounced()).containsExactlyInAnyOrderElementsOf(newcomers);
    }

    @Test
    void addingPeopleWhoAreAllInTheChat_changesNothing_alsoAfterTheFollowEnded() {
        jdbcTemplate.update("delete from follow where follower_id = ?", member);

        assertThat(add(List.of(member))).containsExactly(member);

        assertThat(membersOfTheChat()).containsExactlyInAnyOrder(owner.id(), member);
        verify(chatEventPublisher, never()).publish(ArgumentMatchers.any());
    }

    @Test
    void addingTwentyPeople_asksAndLocksAsOftenAsAddingOne() {
        List<Long> one = friendsOf(owner, 1);
        List<Long> twenty = friendsOf(owner, 20);

        Cost ofOne = costOfAdding(one);
        Cost ofTwenty = costOfAdding(twenty);

        assertThat(membersOfTheChat()).hasSize(23);
        assertThat(ofOne).isEqualTo(new Cost(2, 1, 2));
        assertThat(ofTwenty).isEqualTo(ofOne);
    }

    private Cost costOfAdding(List<Long> people) {
        clearInvocations(permissionService);
        Statements statements = StatementCounter.preparedStatements(() -> add(people));
        return new Cost(
                mockingDetails(permissionService).getInvocations().size(),
                count(statements, "from chat_room where id = ? for no key update"),
                count(statements, " from follow "));
    }

    private static long count(Statements statements, String fragment) {
        return statements.statements().stream()
                .filter(statement -> statement.sql().toLowerCase().contains(fragment))
                .count();
    }

    private List<Long> add(List<Long> people) {
        Map<String, Object> added = mutation(
                owner,
                "addChatRoomMembers(input: { chatRoomId: %s, userIds: %s })".formatted(chat, people),
                "... on AddChatRoomMembersResponse { members { user { id } } }");
        assertThat(added.get("__typename")).isEqualTo("AddChatRoomMembersResponse");
        return ((List<?>) added.get("members"))
                .stream()
                        .map(row -> (Map<?, ?>) ((Map<?, ?>) row).get("user"))
                        .map(user -> Long.valueOf((String) user.get("id")))
                        .toList();
    }

    private List<Long> peopleAnnounced() {
        ArgumentCaptor<ChatRoomEvent> events = ArgumentCaptor.forClass(ChatRoomEvent.class);
        verify(chatEventPublisher, atLeastOnce()).publish(events.capture());
        return events.getAllValues().stream()
                .filter(ChatRoomMemberAddedEvent.class::isInstance)
                .map(event ->
                        ((ChatRoomMemberAddedEvent) event).member().getUser().getId())
                .toList();
    }

    private List<Long> membersOfTheChat() {
        return jdbcTemplate.queryForList(
                "select user_id from chat_room_member where chat_room_id = ?", Long.class, Long.valueOf(chat));
    }

    private List<Long> friendsOf(Account person, int howMany) {
        return Stream.generate(AbstractFollowIntegrationTest::nativeId)
                .limit(howMany)
                .peek(friend -> {
                    jdbcTemplate.update(
                            "insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                                    + " values (?, ?, ?, 'Chat', 'Friend', 'en')",
                            friend,
                            "asc-friend-" + friend,
                            "ascfriend" + friend);
                    insertFollow(person.id(), friend);
                    insertFollow(friend, person.id());
                })
                .toList();
    }

    private void insertFollow(Long follower, Long following) {
        jdbcTemplate.update(
                "insert into follow (id, follower_id, following_id, created_date) values (?, ?, ?, now())",
                nativeId(),
                follower,
                following);
    }
}
