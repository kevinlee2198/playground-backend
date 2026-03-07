package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.notification.ChatRoomRole;

public record InvalidRoleTransitionError(String message, ChatRoomRole currentRole, ChatRoomRole requestedRole) {}
