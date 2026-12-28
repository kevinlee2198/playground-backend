package com.wilton.playground.user.controller.dto;

public record UnfollowUserResponseGraphQLDto(Long userId, UserGraphQLDto user, boolean wasMutualFollow) {}
