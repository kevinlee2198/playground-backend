package com.wilton.playground.league.shared.controller.dto;

/**
 * GraphQL {@code InvitationRecipientInput @oneOf} — exactly one field is non-null. The schema
 * enforces the oneOf constraint; the converter trusts that contract.
 */
public record InvitationRecipientInputGraphQLDto(Long userId, String email) {}
