package com.wilton.playground.common.test;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public final class TestConstants {
    private TestConstants() {}

    public static final Long USER_1_ID = 1L;
    public static final String USER_1_KEYCLOAK_SUB = "test-user-1-sub";
    public static final String USER_1_USERNAME = "testuser1";

    public static final Long USER_2_ID = 2L;
    public static final String USER_2_KEYCLOAK_SUB = "test-user-2-sub";
    public static final String USER_2_USERNAME = "testuser2";

    public static final Long USER_3_ID = 3L;
    public static final String USER_3_KEYCLOAK_SUB = "test-user-3-sub";
    public static final String USER_3_USERNAME = "testuser3";

    public static final LocalDate BIRTH_DATE = LocalDate.of(1990, 5, 15);

    public static final Long GAME_1_ID = 200L;
    public static final Long GAME_2_ID = 201L;

    public static final Long TEST_AUDITOR_ID = 0L;

    public static final CommunityAccess NO_COMMUNITIES =
            new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of());

    public static PlaygroundUser playgroundUser(Long id, String keycloakSub) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setKeycloakSub(keycloakSub);
        user.setBirthDate(BIRTH_DATE);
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

    public static PlaygroundPrincipal principal(Long userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser-" + userId,
                "test-" + userId + "@example.com",
                "Test",
                "User",
                "Test User " + userId,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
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

    public static Game game(Long id, SportType sportType, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(sportType);
        game.setGameStatus(status);
        game.setStartDate(Instant.parse("2026-03-15T18:00:00Z"));
        return game;
    }

    public static Game basketballGame(Long id) {
        return game(id, SportType.BASKETBALL, GameStatus.SCHEDULED);
    }

    public static Game game1() {
        return basketballGame(GAME_1_ID);
    }

    public static Game game2() {
        return basketballGame(GAME_2_ID);
    }

    public static GameMember gameMember(Long id, PlaygroundUser user, Game game, GameRole role) {
        GameMember member = new GameMember();
        member.setId(id);
        member.setUser(user);
        member.setGame(game);
        member.setRole(role);
        return member;
    }
}
