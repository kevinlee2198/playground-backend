package com.wilton.playground.league.casual.controller.dto;

public record UpdateGroupInputGraphQLDto(
        Long groupId, String name, String description, String timezone, Long logoResourceId, Long expectedVersion) {}
