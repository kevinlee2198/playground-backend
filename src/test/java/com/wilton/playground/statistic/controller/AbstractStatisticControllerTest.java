package com.wilton.playground.statistic.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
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

public class AbstractStatisticControllerTest {

    @Mock
    private PlayerService playerService;

    @Mock
    private GameService gameService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private ConversionService conversionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    private TestStatisticController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new TestStatisticController(
                playerService, gameService, gameMetadataService, conversionService, blockedUserContext);
    }

    @Nested
    class BatchMapPlayerBlocking {

        @Test
        void blockedPlayer_fieldsRedacted() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player blockedPlayer = createPlayer(1L, "blocked-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "blocked-user", "John", "Doe");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(blockedPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(blockedPlayer, PlayerGraphQLDto.class))
                    .thenReturn(fullDto);
            when(blockedUserContext.isBlocked("viewer", "blocked-user")).thenReturn(true);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertEquals(1L, player.getId());
            assertNull(player.getFirstName());
            assertNull(player.getLastName());
            assertNull(player.getUserId());
        }

        @Test
        void nonBlockedPlayer_fieldsPreserved() {
            PlaygroundPrincipal principal = createPrincipal("viewer");
            Player normalPlayer = createPlayer(2L, "friend-user");
            PlayerGraphQLDto fullDto = createPlayerDto(2L, "friend-user", "Jane", "Smith");

            TestStatisticDto scoreDto = new TestStatisticDto(2L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(normalPlayer), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(normalPlayer, PlayerGraphQLDto.class))
                    .thenReturn(fullDto);
            when(blockedUserContext.isBlocked("viewer", "friend-user")).thenReturn(false);

            Map<TestStatisticDto, PlayerGraphQLDto> result =
                    controller.exposedBatchMapPlayer(List.of(scoreDto), principal);

            PlayerGraphQLDto player = result.get(scoreDto);
            assertNotNull(player);
            assertEquals("Jane", player.getFirstName());
            assertEquals("Smith", player.getLastName());
        }

        @Test
        void anonymousPrincipal_noRedaction() {
            Player player = createPlayer(1L, "some-user");
            PlayerGraphQLDto fullDto = createPlayerDto(1L, "some-user", "John", "Doe");

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playerService.getPlayers(any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(player), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(fullDto);

            Map<TestStatisticDto, PlayerGraphQLDto> result = controller.exposedBatchMapPlayer(List.of(scoreDto), null);

            PlayerGraphQLDto resultDto = result.get(scoreDto);
            assertEquals("John", resultDto.getFirstName());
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
        player.setFirstName("Test");
        player.setLastName("Player");
        return player;
    }

    private PlayerGraphQLDto createPlayerDto(Long id, String userId, String firstName, String lastName) {
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(id);
        dto.setUserId(userId);
        dto.setFirstName(firstName);
        dto.setLastName(lastName);
        return dto;
    }

    // Test subclass to expose the protected method
    static class TestStatisticController extends AbstractStatisticController {
        TestStatisticController(
                PlayerService playerService,
                GameService gameService,
                GameMetadataService gameMetadataService,
                ConversionService conversionService,
                BlockedUserContext blockedUserContext) {
            super(playerService, gameService, gameMetadataService, conversionService, blockedUserContext);
        }

        <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> exposedBatchMapPlayer(
                List<T> scoreDtos, PlaygroundPrincipal principal) {
            return batchMapPlayer(scoreDtos, principal);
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
