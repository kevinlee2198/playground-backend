package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.FriendshipStatus;

public record FriendshipFilterInput(FriendshipStatus friendshipStatus, FriendshipDirection direction) {}
