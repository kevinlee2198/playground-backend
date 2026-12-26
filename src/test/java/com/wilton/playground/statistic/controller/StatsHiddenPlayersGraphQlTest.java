package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.TennisStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.statistic.service.BaseballBattingStatsService;
import com.wilton.playground.statistic.service.BaseballFieldingStatsService;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.FootballDefensiveStatsService;
import com.wilton.playground.statistic.service.FootballOffensiveStatsService;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import com.wilton.playground.statistic.service.PickleballStatsService;
import com.wilton.playground.statistic.service.TennisStatsService;
import com.wilton.playground.statistic.service.VolleyballStatsService;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.BeanFactory;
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
import org.springframework.util.StringUtils;

@GraphQlTest({
    BasketballStatsController.class,
    FootballOffensiveStatsController.class,
    FootballDefensiveStatsController.class,
    FootballSpecialTeamsStatsController.class,
    PickleballStatsController.class,
    TennisStatsController.class,
    BaseballBattingStatsController.class,
    BaseballPitchingStatsController.class,
    BaseballFieldingStatsController.class,
    VolleyballStatsController.class
})
@MockitoBean(
        types = {
            BasketballStatsService.class,
            FootballOffensiveStatsService.class,
            FootballDefensiveStatsService.class,
            FootballSpecialTeamsStatsService.class,
            PickleballStatsService.class,
            TennisStatsService.class,
            BaseballBattingStatsService.class,
            BaseballPitchingStatsService.class,
            BaseballFieldingStatsService.class,
            VolleyballStatsService.class,
            GameService.class,
            GameGraphQLDtoFactory.class
        })
class StatsHiddenPlayersGraphQlTest extends AbstractGraphQlTest {

    private static final long VIEWER_ID = 1L;
    private static final long PLAYER_ID = 5L;
    private static final long GAME_ID = 10L;

    @Autowired
    private HiddenUsers hiddenUsers;

    @Autowired
    private BeanFactory beanFactory;

    @MockitoBean
    private PlaygroundUserRepository playgroundUserRepository;

    @MockitoBean
    private ConversionService conversionService;

    static Stream<Arguments> everyRowType() {
        return Stream.of(
                row(
                        "BasketballStats",
                        BasketballStatsGraphQLDto.class,
                        beans -> beans.getBean(BasketballStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "FootballOffensiveStats",
                        FootballOffensiveStatsGraphQLDto.class,
                        beans -> beans.getBean(FootballOffensiveStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "FootballDefensiveStats",
                        FootballDefensiveStatsGraphQLDto.class,
                        beans -> beans.getBean(FootballDefensiveStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "FootballSpecialTeamsStats",
                        FootballSpecialTeamsStatsGraphQLDto.class,
                        beans -> beans.getBean(FootballSpecialTeamsStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "PickleballStats",
                        PickleballStatsGraphQLDto.class,
                        beans -> beans.getBean(PickleballStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "TennisStats",
                        TennisStatsGraphQLDto.class,
                        beans -> beans.getBean(TennisStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "BaseballBattingStats",
                        BaseballBattingStatsGraphQLDto.class,
                        beans -> beans.getBean(BaseballBattingStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "BaseballPitchingStats",
                        BaseballPitchingStatsGraphQLDto.class,
                        beans -> beans.getBean(BaseballPitchingStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "BaseballFieldingStats",
                        BaseballFieldingStatsGraphQLDto.class,
                        beans -> beans.getBean(BaseballFieldingStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())),
                row(
                        "VolleyballStats",
                        VolleyballStatsGraphQLDto.class,
                        beans -> beans.getBean(VolleyballStatsService.class)
                                .getStats(any(), any(), any(), any(), any(), any())));
    }

    private static Arguments row(
            String type,
            Class<? extends AbstractStatisticGraphQLDto> rowType,
            Function<BeanFactory, Window<?>> storedRows) {
        return arguments(type, rowType, storedRows);
    }

    @Test
    @Tag("conventions")
    void everyRowType_coversEveryStatisticDto() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(AbstractStatisticGraphQLDto.class));
        List<String> dtos = scanner.findCandidateComponents(AbstractStatisticGraphQLDto.class.getPackageName()).stream()
                .map(BeanDefinition::getBeanClassName)
                .toList();

        assertThat(everyRowType().map(row -> ((Class<?>) row.get()[1]).getName()))
                .containsExactlyInAnyOrderElementsOf(dtos);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRowType")
    <T extends AbstractStatisticGraphQLDto> void rowOfSomeoneInABlock_showsTheHandleOfItsGame(
            String type, Class<T> rowType, Function<BeanFactory, Window<?>> storedRows)
            throws ReflectiveOperationException {
        PlaygroundPrincipal viewer = TestConstants.principal(VIEWER_ID);
        setAuthentication(viewer);
        stubBlockedUser(VIEWER_ID, PLAYER_ID);
        T row = rowType.getConstructor().newInstance();
        row.setUserId(PLAYER_ID);
        row.setGameId(GAME_ID);
        when((Object) storedRows.apply(beanFactory))
                .thenReturn(Window.from(Collections.singletonList(null), ScrollPosition::offset, false));
        when(conversionService.convert(any(), eq(rowType))).thenReturn(row);
        UserGraphQLDto player = stubPlayer();
        String queryField = StringUtils.uncapitalize(type);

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
