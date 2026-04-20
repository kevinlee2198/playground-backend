package com.wilton.playground.league.shared.controller.dto.error;

/**
 * GraphQL {@code InvitationNotFoundError} — shared across both the league (this module) and game
 * (core module) invitation surfaces. The schema defines the type once in {@code game.graphqls};
 * both DTOs map to it via the union-type resolver's simple-name match.
 */
public record InvitationNotFoundError(String message) {}
