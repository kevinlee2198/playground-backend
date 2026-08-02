package com.wilton.playground.league.shared.security;

/**
 * Cerbos resource-kind identifiers for every league-module policy. Centralised here so the kind
 * string for a given policy lives in exactly one place — services and schema contributors that
 * build a {@code PermissionResource} reference these constants instead of inlining the literal,
 * preventing the drift that arises when the same kind is duplicated across classes.
 *
 * <p>Each constant must match the {@code resource} name in the corresponding {@code
 * cerbos/policies/*.yaml} file.
 */
public final class ResourceKinds {

    public static final String ORGANIZATION = "organization";
    public static final String ORGANIZATION_ADMIN = "organization_admin";
    public static final String LEAGUE = "league";
    public static final String LEAGUE_MEMBERSHIP = "league_membership";
    public static final String SEASON = "season";
    public static final String LEAGUE_TEAM = "league_team";
    public static final String LEAGUE_PLAYER = "league_player";
    public static final String GAME_RESULT = "game_result";
    public static final String INVITATION = "invitation";
    public static final String INVITE_LINK = "invite_link";
    public static final String GROUP = "group";
    public static final String GROUP_MEMBERSHIP = "group_membership";
    public static final String GROUP_PLAYER = "group_player";
    public static final String GAME_SERIES = "game_series";

    private ResourceKinds() {}
}
