package com.wilton.playground.league.casual.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.TestGameControllerConfiguration;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.casual.controller.converter.GameSeriesToGameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameContextGroupContributor.class)
@Import(TestGameControllerConfiguration.class)
class GameContextGroupContributorGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 900L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final LocalDate OCCURRENCE = LocalDate.of(2026, 5, 5);

    private static final String QUERY = """
            query {
              game(id: 900) {
                group { id }
                sourceSeries { id rrule }
                sourceOccurrence { localOccurrenceDate startInstant isSkipped materializedGame { id } series { id } }
              }
            }
            """;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private GameSeriesService gameSeriesService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameCapabilityService gameCapabilityService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameRepository gameRepository;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    private GameSeries series;

    @BeforeEach
    void setUp() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        Game game = new Game();
        game.setId(GAME_ID);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(GAME_ID);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-05-05T22:00:00Z"));
        gameDto.setVisibility(GameVisibility.PRIVATE);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setGroupId(GROUP_ID);
        gameDto.setSourceSeriesId(SERIES_ID);
        gameDto.setSourceOccurrenceDate(OCCURRENCE);
        when(gameService.getGameStrict(eq(GAME_ID), any(), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);

        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setRrule("FREQ=WEEKLY;BYDAY=TU");
        series.setDtstart(Instant.parse("2026-04-21T23:00:00Z"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
        series.setStatus(GameSeriesStatus.ENDED);
        when(conversionService.convert(any(GameSeries.class), eq(GameSeriesGraphQLDto.class)))
                .thenAnswer(inv -> new GameSeriesToGameSeriesGraphQLDto().convert(inv.getArgument(0)));
        GroupGraphQLDto groupDto = new GroupGraphQLDto();
        groupDto.setId(GROUP_ID);
        when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                .thenReturn(groupDto);
    }

    @Test
    void member_resolvesGroupSeriesAndOccurrence_evenForAnEndedSeries() {
        Group group = new Group();
        group.setId(GROUP_ID);
        when(groupService.findReadableByIds(eq(Set.of(GROUP_ID)), any())).thenReturn(Map.of(GROUP_ID, group));
        when(gameSeriesService.findReadableByIds(eq(Set.of(SERIES_ID)), any())).thenReturn(Map.of(SERIES_ID, series));
        graphQlTester
                .document(QUERY)
                .execute()
                .path("game.group.id")
                .entity(String.class)
                .isEqualTo("99")
                .path("game.sourceSeries.id")
                .entity(String.class)
                .isEqualTo("300")
                .path("game.sourceOccurrence.localOccurrenceDate")
                .entity(String.class)
                .isEqualTo("2026-05-05")
                .path("game.sourceOccurrence.startInstant")
                .entity(String.class)
                .isEqualTo("2026-05-05T22:00:00Z")
                .path("game.sourceOccurrence.materializedGame.id")
                .entity(String.class)
                .isEqualTo("900")
                .path("game.sourceOccurrence.series.id")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void nonMember_getsNullForAllThreeFields() {
        when(groupService.findReadableByIds(any(), any())).thenReturn(Map.of());
        when(gameSeriesService.findReadableByIds(any(), any())).thenReturn(Map.of());

        graphQlTester
                .document(QUERY)
                .execute()
                .path("game.group")
                .valueIsNull()
                .path("game.sourceSeries")
                .valueIsNull()
                .path("game.sourceOccurrence")
                .valueIsNull();
    }
}
