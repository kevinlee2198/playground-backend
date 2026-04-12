package com.wilton.playground.core.controller.dto;

public record SendGameInvitationItemResultGraphQLDto(Long userId, GameInvitationGraphQLDto invitation, Object error) {}
