package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.ADD;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.DELETE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.DEMOTE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.LEAVE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.PROMOTE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.REMOVE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.SEND;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.TRANSFER;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.DIRECT;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.GROUP;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.OF_A_LEAGUE_OR_GROUP;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.service.ChatAction;
import com.wilton.playground.notification.service.ChatMemberAction;
import com.wilton.playground.notification.service.ChatQuestion;
import com.wilton.playground.notification.service.ChatQuestion.OfChat;
import com.wilton.playground.notification.service.ChatQuestion.OfMember;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class ChatRules {

    private static final String MESSAGE = "chat-message";
    private static final String ROOM = "chat-room";

    private static final Set<PlaygroundResourceAction> ANY_ROLE_CHANGE = Set.of(PROMOTE, DEMOTE, TRANSFER);

    static final Map<ChatAction, ChatRule> CHAT_RULES = Map.ofEntries(
            rule(ChatAction.SEND_MESSAGE, MESSAGE, Set.of(SEND), Set.of(Kind.values()), ChatRules::isOpenToTheViewer),
            rule(ChatAction.MODERATE_MESSAGES, MESSAGE, Set.of(DELETE), Set.of(GROUP, OF_A_LEAGUE_OR_GROUP), always()),
            rule(ChatAction.ADD_MEMBER, ROOM, Set.of(ADD), Set.of(GROUP), always()),
            rule(
                    ChatAction.LEAVE,
                    ROOM,
                    Set.of(LEAVE),
                    Set.of(GROUP),
                    state -> state.viewerRole() != ChatRoomRole.OWNER));

    static final Map<ChatMemberAction, ChatRule> MEMBER_RULES = Map.ofEntries(
            rule(ChatMemberAction.REMOVE, ROOM, Set.of(REMOVE), Set.of(GROUP), ChatRules::viewerOutranksTheMember),
            rule(
                    ChatMemberAction.CHANGE_ROLE,
                    ROOM,
                    ANY_ROLE_CHANGE,
                    Set.of(GROUP),
                    ChatRules::viewerOutranksTheMember));

    private ChatRules() {}

    static ChatRule ruleFor(ChatQuestion question) {
        return switch (question) {
            case OfChat ofChat -> CHAT_RULES.get(ofChat.action());
            case OfMember ofMember -> MEMBER_RULES.get(ofMember.action());
        };
    }

    record ChatRule(
            String resourceKind,
            Set<PlaygroundResourceAction> policyActions,
            Set<Kind> kinds,
            Predicate<ChatState> possibleNow) {}

    private static <A extends Enum<A>> Map.Entry<A, ChatRule> rule(
            A action,
            String resourceKind,
            Set<PlaygroundResourceAction> policyActions,
            Set<Kind> kinds,
            Predicate<ChatState> possibleNow) {
        return Map.entry(action, new ChatRule(resourceKind, policyActions, kinds, possibleNow));
    }

    private static Predicate<ChatState> always() {
        return _ -> true;
    }

    private static boolean isOpenToTheViewer(ChatState state) {
        return !state.closed() && (state.kind() != DIRECT || state.mayChatWithTheOther());
    }

    private static boolean viewerOutranksTheMember(ChatState state) {
        return switch (state.viewerRole()) {
            case OWNER -> state.memberRole() == ChatRoomRole.ADMIN || state.memberRole() == ChatRoomRole.MEMBER;
            case ADMIN -> state.memberRole() == ChatRoomRole.MEMBER;
            case null, default -> false;
        };
    }
}
