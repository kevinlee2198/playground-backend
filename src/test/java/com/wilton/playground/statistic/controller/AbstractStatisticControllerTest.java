package com.wilton.playground.statistic.controller;

import static com.wilton.playground.user.service.impl.TestPersonDisplayConfiguration.personDisplayWithKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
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

class AbstractStatisticControllerTest {

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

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
        controller = new TestStatisticController(
                playgroundUserRepository,
                gameService,
                gameGraphQLDtoFactory,
                conversionService,
                new HiddenUsers(personDisplayWithKey("controller-unit-test-hidden-user-key-0123456789")));
    }

    @Nested
    class BatchMapUser {

        @Test
        void hiddenUserOnTwoGames_mappedToEachGamesOwnHandle_withOneLookup() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser user = createUser(5L);
            TestStatisticDto onOneGame = new TestStatisticDto(5L, 10L);
            TestStatisticDto onAnotherGame = new TestStatisticDto(5L, 11L);
            when(blockedUserContext.isBlocked(5L)).thenReturn(true);
            when(playgroundUserRepository.findByIdIn(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(user), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(createUserDto(5L));

            Map<TestStatisticDto, Object> result =
                    controller.exposedBatchMapUser(List.of(onOneGame, onAnotherGame), principal, blockedUserContext);

            assertInstanceOf(HiddenUserGraphQLDto.class, result.get(onOneGame));
            assertInstanceOf(HiddenUserGraphQLDto.class, result.get(onAnotherGame));
            assertFalse(result.get(onOneGame).equals(result.get(onAnotherGame)), "same handle on both games");
            verify(playgroundUserRepository, times(1)).findByIdIn(any(), any(), any(), any());
        }

        @Test
        void user_isMapped() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser user = createUser(1L);
            UserGraphQLDto userDto = createUserDto(1L);

            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(playgroundUserRepository.findByIdIn(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(user), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);

            Map<TestStatisticDto, Object> result =
                    controller.exposedBatchMapUser(List.of(scoreDto), principal, blockedUserContext);

            assertSame(userDto, result.get(scoreDto));
        }

        @Test
        void missingUser_mappedToNull() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            TestStatisticDto scoreDto = new TestStatisticDto(99L, 1L);

            when(playgroundUserRepository.findByIdIn(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), i -> ScrollPosition.offset(), false));

            Map<TestStatisticDto, Object> result = controller.exposedBatchMapUser(List.of(scoreDto), principal, null);

            assertNull(result.get(scoreDto));
        }

        @Test
        void multipleScoreDtosForSameUser_allMapped() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser user = createUser(5L);
            UserGraphQLDto userDto = createUserDto(5L);

            TestStatisticDto scoreDto1 = new TestStatisticDto(5L, 10L);
            TestStatisticDto scoreDto2 = new TestStatisticDto(5L, 11L);

            when(playgroundUserRepository.findByIdIn(any(), any(), any(), any()))
                    .thenReturn(Window.from(List.of(user), i -> ScrollPosition.offset(), false));
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);

            Map<TestStatisticDto, Object> result =
                    controller.exposedBatchMapUser(List.of(scoreDto1, scoreDto2), principal, null);

            assertSame(userDto, result.get(scoreDto1));
            assertSame(userDto, result.get(scoreDto2));
        }
    }

    @Nested
    class BatchMapGame {

        @Test
        void gamesAreMappedCorrectlyFromFactory() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            TestStatisticDto scoreDto = new TestStatisticDto(1L, 10L);

            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(10L);

            Game game = new Game();
            game.setId(10L);

            when(gameService.getGames(any(Set.class), any(Scrollable.class), any(), any()))
                    .thenReturn(Window.from(List.of(game), i -> ScrollPosition.offset(), false));
            when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(10L, gameDto));

            Map<TestStatisticDto, GameGraphQLDto> result = controller.exposedBatchMapGame(List.of(scoreDto), principal);

            assertNotNull(result.get(scoreDto));
            assertEquals(10L, result.get(scoreDto).getId());
        }

        @Test
        void missingGame_mappedToNull() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            TestStatisticDto scoreDto = new TestStatisticDto(1L, 99L);

            when(gameService.getGames(any(Set.class), any(Scrollable.class), any(), any()))
                    .thenReturn(Window.from(List.of(), i -> ScrollPosition.offset(), false));
            when(gameGraphQLDtoFactory.createMap(List.of())).thenReturn(Map.of());

            Map<TestStatisticDto, GameGraphQLDto> result = controller.exposedBatchMapGame(List.of(scoreDto), principal);

            assertNull(result.get(scoreDto));
        }

        @Test
        void multipleScoreDtosForSameGame_allMapped() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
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
                    controller.exposedBatchMapGame(List.of(scoreDto1, scoreDto2), principal);

            assertNotNull(result.get(scoreDto1));
            assertNotNull(result.get(scoreDto2));
            assertEquals(10L, result.get(scoreDto1).getId());
            assertEquals(10L, result.get(scoreDto2).getId());
        }
    }

    private PlaygroundUser createUser(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        return user;
    }

    private UserGraphQLDto createUserDto(Long id) {
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId(id);
        return dto;
    }

    static class TestStatisticController extends AbstractStatisticController<TestStatisticDto> {
        TestStatisticController(
                PlaygroundUserRepository playgroundUserRepository,
                GameService gameService,
                GameGraphQLDtoFactory gameGraphQLDtoFactory,
                ConversionService conversionService,
                HiddenUsers hiddenUsers) {
            super(
                    StatCategory.BASKETBALL,
                    TestStatisticDto.class,
                    mock(StatisticService.class),
                    playgroundUserRepository,
                    gameService,
                    gameGraphQLDtoFactory,
                    conversionService,
                    hiddenUsers);
        }

        Map<TestStatisticDto, Object> exposedBatchMapUser(
                List<TestStatisticDto> scoreDtos,
                PlaygroundPrincipal principal,
                BlockedUserContext blockedUserContext) {
            return batchMapUser(scoreDtos, principal, blockedUserContext);
        }

        Map<TestStatisticDto, GameGraphQLDto> exposedBatchMapGame(
                List<TestStatisticDto> scoreDtos, PlaygroundPrincipal principal) {
            return batchMapGame(scoreDtos, principal);
        }
    }

    static class TestStatisticDto extends AbstractStatisticGraphQLDto {
        TestStatisticDto(Long userId, Long gameId) {
            setUserId(userId);
            setGameId(gameId);
        }
    }
}
