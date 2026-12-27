package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.ChatRoomMember;

public interface ChatActions {

    boolean can(ChatQuestion question, PlaygroundPrincipal principal);

    void require(ChatQuestion question, PlaygroundPrincipal principal);

    LockedMembers lockAndRequire(ChatQuestion question, PlaygroundPrincipal principal);

    record LockedMembers(ChatRoomMember caller, ChatRoomMember member) {}
}
