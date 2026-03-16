package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.FriendshipStatus;
import java.time.Instant;

public record FriendshipGraphQLDto(
        Long id, UserGraphQLDto requester, UserGraphQLDto addressee, FriendshipStatus status, Instant createdDate) {}
