package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.shared.Action.ADD_MEMBER;
import static com.wilton.playground.common.shared.Action.CHANGE_ROLE;
import static com.wilton.playground.common.shared.Action.LEAVE;
import static com.wilton.playground.common.shared.Action.MODERATE_MESSAGES;
import static com.wilton.playground.common.shared.Action.REMOVE;
import static com.wilton.playground.common.shared.Action.SEND_MESSAGE;
import static com.wilton.playground.common.shared.ChatRoomRole.ADMIN;
import static com.wilton.playground.common.shared.ChatRoomRole.MEMBER;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.DIRECT;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.GROUP;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.OF_A_LEAGUE_OR_GROUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.impl.ChatRules.ChatRule;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class ChatRulesTest {

    private static final Long ROOM_ID = 1L;
    private static final Long MEMBER_ID = 2L;
    private static final Set<Action> ABOUT_A_CHAT = Set.of(SEND_MESSAGE, ADD_MEMBER, MODERATE_MESSAGES, LEAVE);
    private static final Set<Action> ABOUT_A_MEMBER = Set.of(REMOVE, CHANGE_ROLE);

    @Nested
    @Tag("conventions")
    class Questions {

        @ParameterizedTest
        @EnumSource(Action.class)
        void exactlyWhatHasARule_canBeAsked(Action action) {
            assertThat(ChatRules.RULES.containsKey(action))
                    .isEqualTo(ABOUT_A_CHAT.contains(action) || ABOUT_A_MEMBER.contains(action));

            if (ABOUT_A_CHAT.contains(action)) {
                assertThat(ChatQuestion.ofChat(ROOM_ID, action).action()).isEqualTo(action);
            } else {
                assertThatIllegalArgumentException().isThrownBy(() -> ChatQuestion.ofChat(ROOM_ID, action));
            }
            if (ABOUT_A_MEMBER.contains(action)) {
                assertThat(ChatQuestion.ofMember(ROOM_ID, MEMBER_ID, action).action())
                        .isEqualTo(action);
            } else {
                assertThatIllegalArgumentException()
                        .isThrownBy(() -> ChatQuestion.ofMember(ROOM_ID, MEMBER_ID, action));
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "SEND_MESSAGE,      chat-message, SEND",
        "MODERATE_MESSAGES, chat-message, DELETE",
        "ADD_MEMBER,        chat-room,    ADD",
        "LEAVE,             chat-room,    LEAVE",
        "REMOVE,            chat-room,    REMOVE",
        "CHANGE_ROLE,       chat-room,    PROMOTE DEMOTE TRANSFER"
    })
    void whoMay_isAskedOfThePolicyAs(Action action, String resourceKind, String policyActions) {
        ChatRule rule = ChatRules.RULES.get(action);

        assertThat(rule.resourceKind()).isEqualTo(resourceKind);
        assertThat(rule.policyActions())
                .extracting(PlaygroundResourceAction::name)
                .containsExactlyInAnyOrder(policyActions.split(" "));
    }

    @ParameterizedTest
    @CsvSource({
        "SEND_MESSAGE,      true,  true, true",
        "ADD_MEMBER,        false, true, false",
        "MODERATE_MESSAGES, false, true, true",
        "LEAVE,             false, true, false",
        "REMOVE,            false, true, false",
        "CHANGE_ROLE,       false, true, false"
    })
    void existsIn(Action action, boolean direct, boolean group, boolean ofALeagueOrGroup) {
        Set<Kind> kinds = ChatRules.RULES.get(action).kinds();

        assertThat(kinds.contains(DIRECT)).as("a direct chat").isEqualTo(direct);
        assertThat(kinds.contains(GROUP)).as("a group chat").isEqualTo(group);
        assertThat(kinds.contains(OF_A_LEAGUE_OR_GROUP))
                .as("a league's or group's chat")
                .isEqualTo(ofALeagueOrGroup);
    }

    @ParameterizedTest
    @CsvSource({
        "DIRECT,               false, true,  true",
        "DIRECT,               false, false, false",
        "DIRECT,               true,  true,  false",
        "GROUP,                false, false, true",
        "GROUP,                true,  false, false",
        "OF_A_LEAGUE_OR_GROUP, false, false, true",
        "OF_A_LEAGUE_OR_GROUP, true,  false, false"
    })
    void sending_needsAnOpenChat_andInADirectChatThatTheTwoMayChat(
            Kind kind, boolean closed, boolean mayChatWithTheOther, boolean expected) {
        ChatState state = new ChatState(kind, closed, mayChatWithTheOther, MEMBER, null);

        assertThat(possible(SEND_MESSAGE, state)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"OWNER, false", "ADMIN, true", "MEMBER, true"})
    void leaving_isForEverybodyButTheOwner(ChatRoomRole viewer, boolean expected) {
        assertThat(possible(LEAVE, new ChatState(GROUP, false, false, viewer, null)))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(
            value = Action.class,
            names = {"ADD_MEMBER", "MODERATE_MESSAGES"})
    void whatThePolicyAloneDecides_isAlwaysPossible_alsoInAClosedChat(Action action) {
        assertThat(possible(action, new ChatState(GROUP, false, false, ADMIN, null)))
                .isTrue();
        assertThat(possible(action, new ChatState(GROUP, true, false, ADMIN, null)))
                .isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "REMOVE,      OWNER,  OWNER,  false",
        "REMOVE,      OWNER,  ADMIN,  true",
        "REMOVE,      OWNER,  MEMBER, true",
        "REMOVE,      ADMIN,  OWNER,  false",
        "REMOVE,      ADMIN,  ADMIN,  false",
        "REMOVE,      ADMIN,  MEMBER, true",
        "REMOVE,      MEMBER, OWNER,  false",
        "REMOVE,      MEMBER, ADMIN,  false",
        "REMOVE,      MEMBER, MEMBER, false",
        "CHANGE_ROLE, OWNER,  OWNER,  false",
        "CHANGE_ROLE, OWNER,  ADMIN,  true",
        "CHANGE_ROLE, OWNER,  MEMBER, true"
    })
    void aMember_isRemovedOrGivenARole_byWhoeverRanksAbove(
            Action action, ChatRoomRole viewer, ChatRoomRole member, boolean expected) {
        assertThat(possible(action, new ChatState(GROUP, false, false, viewer, member)))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(ChatRoomRole.class)
    void somebodyWhoIsNotInTheChat_canBeNeitherRemovedNorGivenARole(ChatRoomRole viewer) {
        ChatState state = new ChatState(GROUP, false, false, viewer, null);

        assertThat(possible(REMOVE, state)).isFalse();
        assertThat(possible(CHANGE_ROLE, state)).isFalse();
    }

    private static boolean possible(Action action, ChatState state) {
        return ChatRules.RULES.get(action).possibleNow().test(state);
    }
}
