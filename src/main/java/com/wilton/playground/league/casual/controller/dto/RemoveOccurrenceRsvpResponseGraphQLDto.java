package com.wilton.playground.league.casual.controller.dto;

/** @param rsvp null when the caller is now a non-responder; the re-derived row when a standing covers the date */
public record RemoveOccurrenceRsvpResponseGraphQLDto(OccurrenceRsvpGraphQLDto rsvp) {}
