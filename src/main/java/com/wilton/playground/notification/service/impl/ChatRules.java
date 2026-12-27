package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.notification.service.impl.ChatState.Kind.DIRECT;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.GROUP;
import static com.wilton.playground.notification.service.impl.ChatState.Kind.OF_A_LEAGUE_OR_GROUP;

import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.service.impl.ChatState.Kind;
import com.wilton.playground.user.service.FollowService;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class ChatRules {

    private static final Set<PlaygroundResourceAction> ANY_ROLE_CHANGE = Set.of(
            PlaygroundResourceAction.PROMOTE, PlaygroundResourceAction.DEMOTE, PlaygroundResourceAction.TRANSFER);

    static final Map<Action, ChatRule> RULES = Map.of(
            Action.SEND_MESSAGE,
            message(PlaygroundResourceAction.SEND, Set.of(Kind.values()), ChatRules::isOpenToTheViewer),
            Action.ADD_MEMBER,
            room(Set.of(PlaygroundResourceAction.ADD), _ -> true),
            Action.MODERATE_MESSAGES,
            message(PlaygroundResourceAction.DELETE, Set.of(GROUP, OF_A_LEAGUE_OR_GROUP), _ -> true),
            Action.LEAVE,
            room(Set.of(PlaygroundResourceAction.LEAVE), state -> state.viewerRole() != ChatRoomRole.OWNER),
            Action.REMOVE,
            room(Set.of(PlaygroundResourceAction.REMOVE), ChatRules::viewerOutranksTheMember),
            Action.CHANGE_ROLE,
            room(ANY_ROLE_CHANGE, ChatRules::viewerOutranksTheMember));

    private ChatRules() {}

    record ChatRule(
            String resourceKind,
            Set<PlaygroundResourceAction> policyActions,
            Set<Kind> kinds,
            Predicate<ChatState> possibleNow) {}

    static boolean mayChatWith(Long userId, Long otherUserId, FollowService followService) {
        return followService.areMutualFollows(userId, otherUserId);
    }

    private static ChatRule message(
            PlaygroundResourceAction policyAction, Set<Kind> kinds, Predicate<ChatState> possible) {
        return new ChatRule("chat-message", Set.of(policyAction), kinds, possible);
    }

    private static ChatRule room(Set<PlaygroundResourceAction> policyActions, Predicate<ChatState> possible) {
        return new ChatRule("chat-room", policyActions, Set.of(GROUP), possible);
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
