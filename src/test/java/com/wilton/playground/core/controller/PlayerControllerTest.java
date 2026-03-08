package com.wilton.playground.core.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

@ExtendWith(MockitoExtension.class)
class PlayerControllerTest {

    private PlayerController controller;

    @Mock
    private PlayerService playerService;

    @Mock
    private ConversionService conversionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        controller = new PlayerController(playerService, conversionService, blockedUserContext);
    }

    @Test
    void player_returnsNull_whenBlocked() {
        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setUserId("blocked-user");
        dto.setFirstName("John");

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "blocked-user")).thenReturn(true);

        PlayerGraphQLDto result = controller.player(1L, principal);

        assertNull(result);
    }

    @Test
    void player_returnsFullDto_whenNotBlocked() {
        PlaygroundPrincipal principal = createPrincipal("viewer1");
        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setUserId("other-user");
        dto.setFirstName("John");

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "other-user")).thenReturn(false);

        PlayerGraphQLDto result = controller.player(1L, principal);

        assertNotNull(result);
        assertEquals("John", result.getFirstName());
    }

    @Test
    void player_returnsFullDto_whenAnonymous() {
        Player player = new Player();
        player.setId(1L);
        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setUserId("some-user");
        dto.setFirstName("John");

        when(playerService.getPlayerStrict(1L, null)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);

        PlayerGraphQLDto result = controller.player(1L, null);

        assertNotNull(result);
        assertEquals("John", result.getFirstName());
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
}
