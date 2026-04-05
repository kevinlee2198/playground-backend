package com.wilton.playground.notification.controller.dto.error;

import com.wilton.playground.common.shared.ChatRoomRole;

public record InvalidRoleTransitionError(String message, ChatRoomRole currentRole, ChatRoomRole requestedRole) {}
