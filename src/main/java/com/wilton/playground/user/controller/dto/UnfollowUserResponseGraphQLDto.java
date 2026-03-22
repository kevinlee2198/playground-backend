package com.wilton.playground.user.controller.dto;

public record UnfollowUserResponseGraphQLDto(UserGraphQLDto user, boolean wasMutualFollow) {}
