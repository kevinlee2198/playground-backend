package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.shared.ChatRoomRole.ADMIN;
import static com.wilton.playground.common.shared.ChatRoomRole.MEMBER;
import static com.wilton.playground.notification.service.ChatAction.LEAVE;
import static com.wilton.playground.notification.service.ChatAction.SEND_MESSAGE;
import static com.wilton.playground.notification.service.ChatMemberAction.CHANGE_ROLE;
import static com.wilton.playground.notification.service.ChatMemberAction.REMOVE;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.DIRECT;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.GROUP;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.OF_A_LEAGUE_OR_GROUP;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatMemberAction;
import com.wilton.playground.notification.service.impl.ChatRules.ChatRule;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class ChatRulesTest {

    @Nested
    @Tag("conventions")
    class Questions {

        @ParameterizedTest
        @EnumSource
        void everyActionOnAChat_hasARule(ChatAction action) {
            assertThat(ChatRules.CHAT_RULES).containsKey(action);
        }

        @ParameterizedTest
        @EnumSource
        void everyActionOnAMember_hasARule(ChatMemberAction action) {
            assertThat(ChatRules.MEMBER_RULES).containsKey(action);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "SEND_MESSAGE,      chat-message, SEND",
        "MODERATE_MESSAGES, chat-message, DELETE",
        "ADD_MEMBER,        chat-room,    ADD",
        "LEAVE,             chat-room,    LEAVE"
    })
    void whoMayInAChat_isAskedOfThePolicyAs(ChatAction action, String resourceKind, String policyActions) {
        assertAsks(ChatRules.CHAT_RULES.get(action), resourceKind, policyActions);
    }

    @ParameterizedTest
    @CsvSource({"REMOVE, chat-room, REMOVE", "CHANGE_ROLE, chat-room, PROMOTE DEMOTE TRANSFER"})
    void whoMayWithAMember_isAskedOfThePolicyAs(ChatMemberAction action, String resourceKind, String policyActions) {
        assertAsks(ChatRules.MEMBER_RULES.get(action), resourceKind, policyActions);
    }

    @ParameterizedTest
    @CsvSource({
        "SEND_MESSAGE,      true,  true, true",
        "ADD_MEMBER,        false, true, false",
        "MODERATE_MESSAGES, false, true, true",
        "LEAVE,             false, true, false"
    })
    void anActionOnAChat_existsIn(ChatAction action, boolean direct, boolean group, boolean ofALeagueOrGroup) {
        Set<Kind> kinds = ChatRules.CHAT_RULES.get(action).kinds();

        assertThat(kinds.contains(DIRECT)).as("a direct chat").isEqualTo(direct);
        assertThat(kinds.contains(GROUP)).as("a group chat").isEqualTo(group);
        assertThat(kinds.contains(OF_A_LEAGUE_OR_GROUP))
                .as("a league's or group's chat")
                .isEqualTo(ofALeagueOrGroup);
    }

    @ParameterizedTest
    @EnumSource
    void anActionOnAMember_existsOnlyInAGroupChat(ChatMemberAction action) {
        assertThat(ChatRules.MEMBER_RULES.get(action).kinds()).containsExactly(GROUP);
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
    @EnumSource(names = {"ADD_MEMBER", "MODERATE_MESSAGES"})
    void whatThePolicyAloneDecides_isAlwaysPossible_alsoInAClosedChat(ChatAction action) {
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
            ChatMemberAction action, ChatRoomRole viewer, ChatRoomRole member, boolean expected) {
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

    private static void assertAsks(ChatRule rule, String resourceKind, String policyActions) {
        assertThat(rule.resourceKind()).isEqualTo(resourceKind);
        assertThat(rule.policyActions())
                .extracting(PlaygroundResourceAction::name)
                .containsExactlyInAnyOrder(policyActions.split(" "));
    }

    private static boolean possible(ChatAction action, ChatState state) {
        return ChatRules.CHAT_RULES.get(action).possibleNow().test(state);
    }

    private static boolean possible(ChatMemberAction action, ChatState state) {
        return ChatRules.MEMBER_RULES.get(action).possibleNow().test(state);
    }
}
