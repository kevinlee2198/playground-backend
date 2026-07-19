package com.wilton.playground.league.casual.service.dto;

public record UpdateGroupRequest(
        Long groupId, String name, String description, String timezone, Long logoResourceId, Long expectedVersion) {}
