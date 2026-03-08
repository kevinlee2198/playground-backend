package com.wilton.playground.user.controller;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.QueryUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.PlaygroundUserService;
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
class UserControllerTest {

    private UserController controller;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private PlayerService playerService;

    @Mock
    private ConversionService conversionService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        controller = new UserController(playgroundUserService, playerService, conversionService, blockedUserContext);
    }

    @Test
    void user_returnsNull_whenBlockedById() {
        PlaygroundPrincipal principal = createPrincipal("viewer1");
        PlaygroundUser user = new PlaygroundUser();
        user.setId("blocked-user");
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("blocked-user");

        when(playgroundUserService.getUserStrict(eq("blocked-user"), any(PlaygroundPrincipal.class)))
                .thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "blocked-user")).thenReturn(true);

        UserGraphQLDto result = controller.user(new QueryUserInputGraphQLDto("blocked-user", null), principal);

        assertNull(result);
    }

    @Test
    void user_returnsDto_whenNotBlocked() {
        PlaygroundPrincipal principal = createPrincipal("viewer1");
        PlaygroundUser user = new PlaygroundUser();
        user.setId("other-user");
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("other-user");

        when(playgroundUserService.getUserStrict(eq("other-user"), any(PlaygroundPrincipal.class)))
                .thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        when(blockedUserContext.isBlocked("viewer1", "other-user")).thenReturn(false);

        UserGraphQLDto result = controller.user(new QueryUserInputGraphQLDto("other-user", null), principal);

        assertNotNull(result);
    }

    @Test
    void user_returnsDto_whenAnonymous() {
        PlaygroundUser user = new PlaygroundUser();
        user.setId("some-user");
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("some-user");

        when(playgroundUserService.getUserStrict(eq("some-user"), nullable(PlaygroundPrincipal.class)))
                .thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);

        UserGraphQLDto result = controller.user(new QueryUserInputGraphQLDto("some-user", null), null);

        assertNotNull(result);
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
