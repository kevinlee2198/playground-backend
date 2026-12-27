package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.ChatRoomMember;
import java.util.Map;
import java.util.Set;

public interface ChatActions {

    Map<ChatQuestion, Boolean> can(Set<ChatQuestion> questions, PlaygroundPrincipal principal);

    void require(ChatQuestion question, PlaygroundPrincipal principal);

    LockedMembers lockAndRequire(ChatQuestion question, PlaygroundPrincipal principal);

    record LockedMembers(ChatRoomMember caller, ChatRoomMember member) {}
}
