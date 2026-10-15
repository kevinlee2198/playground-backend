package com.wilton.playground.league.casual.controller.dto;

/** {@code promotedUserId} backs the {@code promotedUser} field (batch-resolved); null when nobody was promoted. */
public record WithdrawFromOccurrenceResponseGraphQLDto(OccurrenceRsvpGraphQLDto rsvp, Long promotedUserId) {}
