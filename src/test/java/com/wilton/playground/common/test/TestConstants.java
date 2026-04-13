package com.wilton.playground.common.test;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Centralized test constants and entity factories. All test files should import from here rather
 * than defining their own user/game/player ID constants or entity construction helpers.
 */
public final class TestConstants {
    private TestConstants() {}

    // =========================================================================
    // User identity constants
    // =========================================================================

    public static final Long USER_1_ID = 1L;
    public static final String USER_1_KEYCLOAK_SUB = "test-user-1-sub";
    public static final String USER_1_USERNAME = "testuser1";

    public static final Long USER_2_ID = 2L;
    public static final String USER_2_KEYCLOAK_SUB = "test-user-2-sub";
    public static final String USER_2_USERNAME = "testuser2";

    public static final Long USER_3_ID = 3L;
    public static final String USER_3_KEYCLOAK_SUB = "test-user-3-sub";
    public static final String USER_3_USERNAME = "testuser3";

    // =========================================================================
    // Common entity ID constants
    // =========================================================================

    public static final Long PLAYER_1_ID = 100L;
    public static final Long PLAYER_2_ID = 101L;
    public static final Long PLAYER_3_ID = 102L;

    public static final Long GAME_1_ID = 200L;
    public static final Long GAME_2_ID = 201L;

    /** Auditor ID for {@code @DataJpaTest} AuditorAware bean. */
    public static final Long TEST_AUDITOR_ID = 0L;

    // =========================================================================
    // PlaygroundUser factories
    // =========================================================================

    /** Creates a PlaygroundUser with the given id and keycloakSub. */
    public static PlaygroundUser playgroundUser(Long id, String keycloakSub) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setKeycloakSub(keycloakSub);
        return user;
    }

    public static PlaygroundUser playgroundUser1() {
        return playgroundUser(USER_1_ID, USER_1_KEYCLOAK_SUB);
    }

    public static PlaygroundUser playgroundUser2() {
        return playgroundUser(USER_2_ID, USER_2_KEYCLOAK_SUB);
    }

    public static PlaygroundUser playgroundUser3() {
        return playgroundUser(USER_3_ID, USER_3_KEYCLOAK_SUB);
    }

    // =========================================================================
    // PlaygroundPrincipal factories
    // =========================================================================

    /** Creates a principal with the given user ID and a default username/email/name. */
    public static PlaygroundPrincipal principal(Long userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser-" + userId,
                "test-" + userId + "@example.com",
                "Test",
                "User",
                "Test User " + userId,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US);
    }

    public static PlaygroundPrincipal principal1() {
        return principal(USER_1_ID);
    }

    public static PlaygroundPrincipal principal2() {
        return principal(USER_2_ID);
    }

    public static PlaygroundPrincipal principal3() {
        return principal(USER_3_ID);
    }

    // =========================================================================
    // Player factories
    // =========================================================================

    /** Creates a Player with the given id, owned by the given PlaygroundUser. */
    public static Player player(Long playerId, PlaygroundUser user) {
        Player player = new Player();
        player.setId(playerId);
        player.setPlaygroundUser(user);
        return player;
    }

    /** Creates a Player with the given id and a PlaygroundUser with the given userId. */
    public static Player player(Long playerId, Long userId) {
        return player(playerId, playgroundUser(userId, "sub-" + userId));
    }

    public static Player player1() {
        return player(PLAYER_1_ID, playgroundUser1());
    }

    public static Player player2() {
        return player(PLAYER_2_ID, playgroundUser2());
    }

    // =========================================================================
    // Game factories
    // =========================================================================

    /** Creates a Game with the given id, sport type, and status. */
    public static Game game(Long id, SportType sportType, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(sportType);
        game.setGameStatus(status);
        game.setStartDate(Instant.parse("2026-03-15T18:00:00Z"));
        return game;
    }

    /** Creates a scheduled basketball game with the given id. */
    public static Game basketballGame(Long id) {
        return game(id, SportType.BASKETBALL, GameStatus.SCHEDULED);
    }

    public static Game game1() {
        return basketballGame(GAME_1_ID);
    }

    public static Game game2() {
        return basketballGame(GAME_2_ID);
    }

    // =========================================================================
    // GameMember factories
    // =========================================================================

    /** Creates a GameMember linking a user to a game with the given role. */
    public static GameMember gameMember(Long id, PlaygroundUser user, Game game, GameRole role) {
        GameMember member = new GameMember();
        member.setId(id);
        member.setUser(user);
        member.setGame(game);
        member.setRole(role);
        return member;
    }
}
