package com.wilton.playground.core.controller.dto;

public record SendGameInvitationItemResultGraphQLDto(
        String userId, GameInvitationGraphQLDto invitation, Object error) {}
