package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.user.domain.FriendshipStatus;

public record InvalidFriendshipStateError(String message, FriendshipStatus currentStatus) {}
