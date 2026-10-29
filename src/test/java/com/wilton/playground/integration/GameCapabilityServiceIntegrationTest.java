package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.dto.GameCapabilities;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** {@code GameCapabilityService} against real Cerbos, with more games than one Cerbos request may hold. */
class GameCapabilityServiceIntegrationTest extends AbstractIntegrationTest {

    // Each game adds five or more resources, so 12 games exceed Cerbos's 50-resource request limit.
    private static final int GAME_COUNT = 12;

    @Autowired
    private GameCapabilityService gameCapabilityService;

    @Test
    void manyOwnedGames_everyGameGetsItsFlags() {
        HttpGraphQlTester owner = authenticatedTester("cap-owner");
        provisionUser(owner);
        Long ownerId = getCurrentUserId(owner);
        List<Long> gameIds = new ArrayList<>();
        for (int i = 0; i < GAME_COUNT; i++) {
            gameIds.add(Long.valueOf(createBasketballGame(owner)));
        }

        Map<Long, GameCapabilities> result = gameCapabilityService.capabilitiesFor(gameIds, principalOf(ownerId));

        assertThat(result).containsOnlyKeys(gameIds);
        assertThat(result.values()).allSatisfy(caps -> {
            assertThat(caps.update()).isTrue();
            assertThat(caps.delete()).isTrue();
            assertThat(caps.start()).isTrue();
            assertThat(caps.cancel()).isTrue();
            assertThat(caps.manageEditors()).isTrue();
            assertThat(caps.enterStats()).isTrue();
            assertThat(caps.end()).isFalse();
        });
    }

    private PlaygroundPrincipal principalOf(Long id) {
        return new PlaygroundPrincipal(
                id,
                "cap-" + id,
                "cap-" + id + "@example.com",
                "Cap",
                "User",
                "Cap User " + id,
                Set.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + "USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private String createBasketballGame(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: PUBLIC,
                            statEntryMode: OPEN
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }
}
