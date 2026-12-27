package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({
    BasketballStatsController.class,
    FootballOffensiveStatsController.class,
    FootballDefensiveStatsController.class,
    FootballSpecialTeamsStatsController.class,
    PickleballStatsController.class,
    SoccerStatsController.class,
    TennisStatsController.class,
    BaseballBattingStatsController.class,
    BaseballPitchingStatsController.class,
    BaseballFieldingStatsController.class,
    VolleyballStatsController.class
})
@MockitoBean(types = {GameService.class, GameGraphQLDtoFactory.class})
class StatsHiddenPlayersGraphQlTest extends AbstractGraphQlTest {

    private static final long VIEWER_ID = 1L;
    private static final long PLAYER_ID = 5L;
    private static final long GAME_ID = 10L;

    @Autowired
    private HiddenUsers hiddenUsers;

    @MockitoBean
    private StatisticService statisticService;

    @MockitoBean
    private PlaygroundUserRepository playgroundUserRepository;

    @MockitoBean
    private ConversionService conversionService;

    @Test
    @Tag("conventions")
    void everyStatisticDto_isTheRowTypeOfACategory() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(AbstractStatisticGraphQLDto.class));
        List<String> dtos = scanner.findCandidateComponents(AbstractStatisticGraphQLDto.class.getPackageName()).stream()
                .map(BeanDefinition::getBeanClassName)
                .toList();

        assertThat(Arrays.stream(StatCategory.values())
                        .map(category -> GameStatsController.rowType(category).getName()))
                .containsExactlyInAnyOrderElementsOf(dtos);
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void rowOfSomeoneInABlock_showsTheHandleOfItsGame(StatCategory category) throws ReflectiveOperationException {
        PlaygroundPrincipal viewer = TestConstants.principal(VIEWER_ID);
        setAuthentication(viewer);
        stubBlockedUser(VIEWER_ID, PLAYER_ID);
        AbstractStatisticGraphQLDto row =
                GameStatsController.rowType(category).getConstructor().newInstance();
        row.setUserId(PLAYER_ID);
        row.setGameId(GAME_ID);
        doReturn(Window.from(Collections.singletonList(null), ScrollPosition::offset, false))
                .when(statisticService)
                .getStats(eq(category), any(), any(), any(), any(), any(), any());
        doReturn(row).when(conversionService).convert(any(), eq(row.getClass()));
        UserGraphQLDto player = stubPlayer();
        String queryField = category.fieldName() + "Stats";

        Map<String, Object> user = graphQlTester
                .document("""
                        query {
                          %s(input: { gameIds: [%d] }, first: 1) {
                            edges { node { user { __typename ... on User { id } ... on HiddenUser { id } } } }
                          }
                        }
                        """.formatted(queryField, GAME_ID))
                .execute()
                .path(queryField + ".edges[0].node.user")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();

        assertThat(user.get("__typename")).isEqualTo("HiddenUser");
        var handle = (HiddenUserGraphQLDto)
                hiddenUsers.onGame(player, GAME_ID, viewer, new BlockedUserContextImpl(VIEWER_ID, userBlockRepository));
        assertThat(handle.id().equals(user.get("id")))
                .as("the handle of the row's game")
                .isTrue();
    }

    private UserGraphQLDto stubPlayer() {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(PLAYER_ID);
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId(PLAYER_ID);
        when(playgroundUserRepository.findByIdIn(any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(user), ScrollPosition::offset, false));
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        return dto;
    }
}
