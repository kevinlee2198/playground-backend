package com.wilton.playground.statistic.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class AbstractStatisticControllerTest {

    @Mock
    private PlayerService playerService;

    @Mock
    private GameService gameService;

    @Mock
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Mock
    private ConversionService conversionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    private TestStatisticController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new TestStatisticController(playerService, gameService, gameGraphQLDtoFactory, conversionService);
    }

    @Nested
    class BatchMapPlayerBlocking {

        @Test
        void blockedPlayer_fieldsRedacted() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player blockedPlayer = createPlayer(1L, "blocked-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "blocked-user");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(blockedPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(blockedPlayer, PlayerGraphQLDto.class))
                    .thenReturn(fullDto);
            when(blockedUserContext.isBlocked("blocked-user")).thenReturn(true);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal, blockedUserContext);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertEquals(1L, player.id());
            assertNull(player.userId());
        }

        @Test
        void nonBlockedPlayer_fieldsPreserved() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player normalPlayer = createPlayer(2L, "friend-user");
            PlayerGraphQLDto fullDto = createPlayerDto(2L, "friend-user");

            TestStatisticDto scoreDto = new TestStatisticDto(2L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(normalPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(normalPlayer, PlayerGraphQLDto.class))
                    .thenReturn(fullDto);
            when(blockedUserContext.isBlocked("friend-user")).thenReturn(false);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal, blockedUserContext);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertNotNull(player.userId());
        }

        @Test
        void anonymousPrincipal_noRedaction() {
            Player player = createPlayer(1L, "some-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "some-user");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(player), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(fullDto);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), null, null);

            PlayerGraphQLDto resultDto = result.get(scoreDto);
            assertNotNull(resultDto.userId());
        }
    }

    @Nested
    class BatchMapGame {

        @Test
        void gamesAreMappedCorrectlyFromFactory() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            TestStatisticDto scoreDto = new TestStatisticDto(1L, 10L);

            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(10L);

            Game game = new Game();
            game.setId(10L);

            when(gameService.getGames(any(Set.class), any(Scrollable.class), any(), any()))
                    .thenReturn(Window.from(List.of(game), i -> ScrollPosition.offset(), false));
            when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(10L, gameDto));

            Map<TestStatisticDto, GameGraphQLDto> result =
                    controller.exposedBatchMapGame(List.of(scoreDto), principal, null);

            assertNotNull(result.get(scoreDto));
            assertEquals(10L, result.get(scoreDto).getId());
        }

        @Test
        void missingGame_mappedToNull() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(gameService.getGames(any(Set.class), any(Scrollable.class), any(), any()))
                    .thenReturn(Window.from(List.of(), i -> ScrollPosition.offset(), false));
            when(gameGraphQLDtoFactory.createMap(List.of())).thenReturn(Map.of());

            Map<TestStatisticDto, GameGraphQLDto> result =
                    controller.exposedBatchMapGame(List.of(scoreDto), principal, null);

            assertNull(result.get(scoreDto));
        }

        @Test
        void multipleScoreDtosForSameGame_allMapped() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            TestStatisticDto scoreDto1 = new TestStatisticDto(1L, 10L);
            TestStatisticDto scoreDto2 = new TestStatisticDto(2L, 10L);

            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(10L);

            Game game = new Game();
            game.setId(10L);

            when(gameService.getGames(any(Set.class), any(Scrollable.class), any(), any()))
                    .thenReturn(Window.from(List.of(game), i -> ScrollPosition.offset(), false));
            when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(10L, gameDto));

            Map<TestStatisticDto, GameGraphQLDto> result =
                    controller.exposedBatchMapGame(List.of(scoreDto1, scoreDto2), principal, null);

            assertNotNull(result.get(scoreDto1));
            assertNotNull(result.get(scoreDto2));
            assertEquals(10L, result.get(scoreDto1).getId());
            assertEquals(10L, result.get(scoreDto2).getId());
        }
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private Player createPlayer(Long id, String userId) {
        Player player = new Player();
        player.setId(id);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        player.setPlaygroundUser(user);
        return player;
    }

    private PlayerGraphQLDto createPlayerDto(Long id, String userId) {
        return new PlayerGraphQLDto(id, null, null, null, userId);
    }

    // Test subclass to expose the protected method
    static class TestStatisticController extends AbstractStatisticController {
        TestStatisticController(
                PlayerService playerService,
                GameService gameService,
                GameGraphQLDtoFactory gameGraphQLDtoFactory,
                ConversionService conversionService) {
            super(playerService, gameService, gameGraphQLDtoFactory, conversionService);
        }

        <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> exposedBatchMapPlayer(
                List<T> scoreDtos, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
            return batchMapPlayer(scoreDtos, principal, blockedUserContext);
        }

        <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> exposedBatchMapGame(
                List<T> scoreDtos, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
            return batchMapGame(scoreDtos, principal, blockedUserContext);
        }
    }

    // Minimal test DTO
    static class TestStatisticDto extends AbstractStatisticGraphQLDto {
        TestStatisticDto(Long playerId, Long gameId) {
            setPlayerId(playerId);
            setGameId(gameId);
        }
    }
}
