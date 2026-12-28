package com.wilton.playground.league.casual.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.controller.converter.GameSeriesToGameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.StandingRsvpToStandingRsvpGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.StandingRsvpGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({StandingRsvpController.class, GameSeriesController.class, GroupController.class})
@Import({GameMetadataResponseFactory.class, RruleValidator.class})
class StandingRsvpControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;

    @MockitoBean
    private StandingRsvpService standingRsvpService;

    @MockitoBean
    private GameSeriesService gameSeriesService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private Venues venues;

    @MockitoBean
    private GroupMembershipService groupMembershipService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(conversionService.convert(any(StandingRsvp.class), eq(StandingRsvpGraphQLDto.class)))
                .thenAnswer(inv -> new StandingRsvpToStandingRsvpGraphQLDto().convert(inv.getArgument(0)));
        when(conversionService.convert(any(GameSeries.class), eq(GameSeriesGraphQLDto.class)))
                .thenAnswer(inv -> new GameSeriesToGameSeriesGraphQLDto().convert(inv.getArgument(0)));
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.TENNIS);
        series.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        series.setStatus(GameSeriesStatus.ACTIVE);
        return series;
    }

    private StandingRsvp standing(RsvpStatus defaultStatus, LocalDate startsFrom) {
        StandingRsvp standing = new StandingRsvp();
        standing.setId(5L);
        standing.setSeriesId(SERIES_ID);
        standing.setUserId(principal.id());
        standing.setDefaultStatus(defaultStatus);
        standing.setStartsFromDate(startsFrom);
        return standing;
    }

    private static final String UPSERT = """
            mutation {
              upsertStandingRsvp(input: { seriesId: 300, defaultStatus: YES, startsFromDate: "2026-05-18" }) {
                __typename
                ... on UpsertStandingRsvpResponse { standingRsvp { id defaultStatus startsFromDate series { id } } }
              }
            }
            """;

    @Nested
    class Upsert {

        @Test
        void happyPath() {
            when(standingRsvpService.upsertStandingRsvp(any(), any()))
                    .thenReturn(standing(RsvpStatus.YES, LocalDate.of(2026, 5, 18)));
            when(gameSeriesService.findReadableByIds(eq(Set.of(SERIES_ID)), any()))
                    .thenReturn(Map.of(SERIES_ID, series()));

            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertStandingRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("UpsertStandingRsvpResponse")
                    .path("upsertStandingRsvp.standingRsvp.defaultStatus")
                    .entity(String.class)
                    .isEqualTo("YES")
                    .path("upsertStandingRsvp.standingRsvp.startsFromDate")
                    .entity(String.class)
                    .isEqualTo("2026-05-18")
                    .path("upsertStandingRsvp.standingRsvp.series.id")
                    .entity(String.class)
                    .isEqualTo("300");

            ArgumentCaptor<UpsertStandingRsvpRequest> request =
                    ArgumentCaptor.forClass(UpsertStandingRsvpRequest.class);
            verify(standingRsvpService).upsertStandingRsvp(request.capture(), eq(principal));
            assertThat(request.getValue())
                    .isEqualTo(new UpsertStandingRsvpRequest(SERIES_ID, RsvpStatus.YES, LocalDate.of(2026, 5, 18)));
        }

        private void assertTypename(RuntimeException thrown, String expected) {
            when(standingRsvpService.upsertStandingRsvp(any(), any())).thenThrow(thrown);
            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertStandingRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo(expected);
        }

        @Test
        void notFound() {
            assertTypename(new GameSeriesNotFoundException(SERIES_ID), "GameSeriesNotFoundError");
        }

        @Test
        void ended() {
            assertTypename(new GameSeriesEndedException(SERIES_ID), "GameSeriesEndedError");
        }

        @Test
        void waitlistIsNotAnAnswer_isASchemaError() {
            graphQlTester
                    .document("""
                            mutation {
                              upsertStandingRsvp(input: { seriesId: 300, defaultStatus: WAITLIST }) { __typename }
                            }
                            """)
                    .execute()
                    .errors()
                    .expect(error -> error.getMessage().contains("WAITLIST"));
        }
    }

    @Nested
    class Remove {

        private static final String REMOVE = """
                mutation {
                  removeStandingRsvp(seriesId: 300) {
                    __typename
                    ... on RemoveStandingRsvpResponse { removed }
                  }
                }
                """;

        @Test
        void removed() {
            when(standingRsvpService.removeStandingRsvp(eq(SERIES_ID), any())).thenReturn(true);

            graphQlTester
                    .document(REMOVE)
                    .execute()
                    .path("removeStandingRsvp.removed")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void notFound() {
            when(standingRsvpService.removeStandingRsvp(eq(SERIES_ID), any()))
                    .thenThrow(new GameSeriesNotFoundException(SERIES_ID));

            graphQlTester
                    .document(REMOVE)
                    .execute()
                    .path("removeStandingRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("GameSeriesNotFoundError");
        }
    }

    @Nested
    class MyStandingRsvp {

        private static final String QUERY = """
                query {
                  group(idOrSlug: "99") {
                    gameSeries(first: 10) { edges { node { id myStandingRsvp { id defaultStatus } } } }
                  }
                }
                """;

        @BeforeEach
        void stubGroup() {
            Group group = new Group();
            group.setId(GROUP_ID);
            GroupGraphQLDto groupDto = new GroupGraphQLDto();
            groupDto.setId(GROUP_ID);
            groupDto.setSlug("tennis");
            groupDto.setName("Tennis");
            groupDto.setVisibility(GroupVisibility.UNLISTED);
            groupDto.setStatus(GroupStatus.ACTIVE);
            groupDto.setTimezone("America/New_York");
            when(groupService.resolveByIdOrSlug(eq("99"), any())).thenReturn(Optional.of(group));
            when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                    .thenReturn(groupDto);
            when(gameSeriesService.findForGroup(eq(GROUP_ID), any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(series()), ScrollPosition::offset, false));
        }

        @Test
        void present() {
            when(standingRsvpService.findMineForSeries(eq(Set.of(SERIES_ID)), any()))
                    .thenReturn(Map.of(SERIES_ID, standing(RsvpStatus.MAYBE, null)));

            graphQlTester
                    .document(QUERY)
                    .execute()
                    .path("group.gameSeries.edges[0].node.myStandingRsvp.defaultStatus")
                    .entity(String.class)
                    .isEqualTo("MAYBE");
        }

        @Test
        void absent_isNull() {
            when(standingRsvpService.findMineForSeries(eq(Set.of(SERIES_ID)), any()))
                    .thenReturn(Map.of());

            graphQlTester
                    .document(QUERY)
                    .execute()
                    .path("group.gameSeries.edges[0].node.myStandingRsvp")
                    .valueIsNull();
        }
    }
}
