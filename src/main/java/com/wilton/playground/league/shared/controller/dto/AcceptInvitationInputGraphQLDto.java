package com.wilton.playground.league.shared.controller.dto;

/**
 * GraphQL {@code AcceptInvitationInput @oneOf} — exactly one of {@code invitationId} or
 * {@code token} is set.
 */
public record AcceptInvitationInputGraphQLDto(Long invitationId, String token) {}
