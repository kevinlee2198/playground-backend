package com.wilton.playground.user.controller.dto;

public record UnfollowUserResponseGraphQLDto(Long userId, boolean wasMutualFollow) {}
