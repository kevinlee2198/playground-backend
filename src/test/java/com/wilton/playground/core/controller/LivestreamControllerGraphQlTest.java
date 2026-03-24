package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.LivestreamProvider;
import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({LivestreamController.class, GameController.class})
class LivestreamControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private LivestreamService livestreamService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    // =========================================================================
    // SchemaMapping: Game.livestreams
    // =========================================================================

    @Test
    void livestreams_returnsLivestreams() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);

        Livestream livestream = new Livestream();
        livestream.setId(10L);
        livestream.setProvider(LivestreamProvider.YOUTUBE);
        livestream.setTitle("My Stream");
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setStreamUrl(URI.create("https://youtube.com/live/abc"));

        LivestreamGraphQLDto livestreamDto = new LivestreamGraphQLDto(
                10L,
                null,
                null,
                LivestreamProvider.YOUTUBE,
                "My Stream",
                null,
                URI.create("https://youtube.com/live/abc"),
                LivestreamStatus.LIVE);

        Window<Livestream> livestreamsWindow = Window.from(List.of(livestream), ScrollPosition::offset, false);

        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(livestreamService.getLivestreamsForGame(eq(1L), any(), eq(principal), any()))
                .thenReturn(livestreamsWindow);
        when(conversionService.convert(livestream, LivestreamGraphQLDto.class)).thenReturn(livestreamDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            livestreams(first: 10) {
                              edges {
                                node {
                                  id
                                  provider
                                  status
                                  title
                                }
                              }
                              pageInfo {
                                hasNextPage
                                hasPreviousPage
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.livestreams.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.livestreams.edges[0].node.provider")
                .entity(String.class)
                .isEqualTo("YOUTUBE")
                .path("game.livestreams.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("LIVE")
                .path("game.livestreams.edges[0].node.title")
                .entity(String.class)
                .isEqualTo("My Stream")
                .path("game.livestreams.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // =========================================================================
    // Mutation: startLivestream
    // =========================================================================

    @Test
    void startLivestream_returnsResponse() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        Livestream livestream = new Livestream();
        livestream.setId(20L);
        livestream.setProvider(LivestreamProvider.YOUTUBE);
        livestream.setTitle("My Stream");
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setStreamUrl(URI.create("https://youtube.com/live/abc"));

        LivestreamGraphQLDto livestreamDto = new LivestreamGraphQLDto(
                20L,
                null,
                null,
                LivestreamProvider.YOUTUBE,
                "My Stream",
                null,
                URI.create("https://youtube.com/live/abc"),
                LivestreamStatus.LIVE);

        when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                .thenReturn(new StartLivestreamRequest(null, null, null, null, null, null));
        when(livestreamService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                .thenReturn(livestream);
        when(conversionService.convert(livestream, LivestreamGraphQLDto.class)).thenReturn(livestreamDto);

        graphQlTester
                .document("""
                        mutation {
                          startLivestream(input: {
                            gameId: 1,
                            provider: YOUTUBE,
                            title: "My Stream",
                            url: "https://youtube.com/live/abc"
                          }) {
                            ... on StartLivestreamResponse {
                              livestream {
                                id
                                provider
                                status
                                title
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("startLivestream.livestream.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("startLivestream.livestream.provider")
                .entity(String.class)
                .isEqualTo("YOUTUBE")
                .path("startLivestream.livestream.status")
                .entity(String.class)
                .isEqualTo("LIVE")
                .path("startLivestream.livestream.title")
                .entity(String.class)
                .isEqualTo("My Stream");
    }

    @Test
    void startLivestream_returnsError_gameNotFound() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                .thenReturn(new StartLivestreamRequest(null, null, null, null, null, null));
        when(livestreamService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          startLivestream(input: {
                            gameId: 99,
                            provider: YOUTUBE,
                            title: "My Stream",
                            url: "https://youtube.com/live/abc"
                          }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("startLivestream.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("startLivestream.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: endLivestream
    // =========================================================================

    @Test
    void endLivestream_returnsResponse() {
        var principal = createPrincipal("user-4");
        setAuthentication(principal);

        Livestream livestream = new Livestream();
        livestream.setId(30L);
        livestream.setProvider(LivestreamProvider.TWITCH);
        livestream.setTitle("Twitch Stream");
        livestream.setStatus(LivestreamStatus.COMPLETE);
        livestream.setStreamUrl(URI.create("https://twitch.tv/live/xyz"));

        LivestreamGraphQLDto livestreamDto = new LivestreamGraphQLDto(
                30L,
                null,
                null,
                LivestreamProvider.TWITCH,
                "Twitch Stream",
                null,
                URI.create("https://twitch.tv/live/xyz"),
                LivestreamStatus.COMPLETE);

        when(conversionService.convert(any(), eq(EndLivestreamRequest.class))).thenReturn(new EndLivestreamRequest());
        when(livestreamService.endLivestream(any(EndLivestreamRequest.class), eq(principal)))
                .thenReturn(livestream);
        when(conversionService.convert(livestream, LivestreamGraphQLDto.class)).thenReturn(livestreamDto);

        graphQlTester
                .document("""
                        mutation {
                          endLivestream(input: { id: 30 }) {
                            ... on EndLivestreamResponse {
                              livestream {
                                id
                                provider
                                status
                                title
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("endLivestream.livestream.id")
                .entity(String.class)
                .isEqualTo("30")
                .path("endLivestream.livestream.provider")
                .entity(String.class)
                .isEqualTo("TWITCH")
                .path("endLivestream.livestream.status")
                .entity(String.class)
                .isEqualTo("COMPLETE")
                .path("endLivestream.livestream.title")
                .entity(String.class)
                .isEqualTo("Twitch Stream");
    }

    // =========================================================================
    // Mutation: updateLivestream
    // =========================================================================

    @Test
    void updateLivestream_returnsResponse() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        Livestream livestream = new Livestream();
        livestream.setId(40L);
        livestream.setProvider(LivestreamProvider.YOUTUBE);
        livestream.setTitle("Updated Title");
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setStreamUrl(URI.create("https://youtube.com/live/def"));

        LivestreamGraphQLDto livestreamDto = new LivestreamGraphQLDto(
                40L,
                null,
                null,
                LivestreamProvider.YOUTUBE,
                "Updated Title",
                null,
                URI.create("https://youtube.com/live/def"),
                LivestreamStatus.LIVE);

        when(conversionService.convert(any(), eq(UpdateLivestreamRequest.class)))
                .thenReturn(new UpdateLivestreamRequest());
        when(livestreamService.updateLivestream(any(UpdateLivestreamRequest.class), eq(principal)))
                .thenReturn(livestream);
        when(conversionService.convert(livestream, LivestreamGraphQLDto.class)).thenReturn(livestreamDto);

        graphQlTester
                .document("""
                        mutation {
                          updateLivestream(input: { id: 40, title: "Updated Title" }) {
                            ... on UpdateLivestreamResponse {
                              livestream {
                                id
                                provider
                                status
                                title
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateLivestream.livestream.id")
                .entity(String.class)
                .isEqualTo("40")
                .path("updateLivestream.livestream.provider")
                .entity(String.class)
                .isEqualTo("YOUTUBE")
                .path("updateLivestream.livestream.status")
                .entity(String.class)
                .isEqualTo("LIVE")
                .path("updateLivestream.livestream.title")
                .entity(String.class)
                .isEqualTo("Updated Title");
    }
}
