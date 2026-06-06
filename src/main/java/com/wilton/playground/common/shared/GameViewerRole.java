package com.wilton.playground.common.shared;

/**
 * The viewer's role for a Game, derived from league context. Distinct from
 * {@link GameRole} (which encodes per-game management roles for non-league games).
 *
 * <p>Precedence: {@code ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR}. {@code SPECTATOR}
 * is the default for non-league games and for league games where the viewer has no
 * other role.
 */
public enum GameViewerRole {
    ADMIN,
    CAPTAIN,
    PARTICIPANT,
    SPECTATOR
}
