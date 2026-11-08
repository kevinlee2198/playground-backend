package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.UrlResolutionErrorCode;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.DuplicateMediaException;
import com.wilton.playground.core.service.exception.GameNotInProgressException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameMediaController.class, GameController.class})
class GameMediaControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameMediaService gameMediaService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ResourceService resourceService;

    // Required by GameController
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
    private FollowingActivityFeedService followingActivityFeedService;

    // =========================================================================
    // Query: resolveUrl
    // =========================================================================

    @Nested
    class ResolveUrl {

        @Test
        void success_returnsResolveUrlResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            setAuthentication(principal);

            UrlResolutionResult result = new UrlResolutionResult(
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://www.youtube.com/watch?v=abc123",
                    "Test Video",
                    "A test video description",
                    "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
                    "https://www.youtube.com/embed/abc123",
                    560,
                    315);

            when(gameMediaService.resolveUrl(eq("https://www.youtube.com/watch?v=abc123"), eq(1L), eq(principal)))
                    .thenReturn(result);

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://www.youtube.com/watch?v=abc123", gameId: "1" }) {
                                ... on ResolveUrlResponse {
                                  type
                                  source
                                  resolvedUrl
                                  title
                                  description
                                  thumbnailUrl
                                  embedUrl
                                  embedWidth
                                  embedHeight
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.type")
                    .entity(String.class)
                    .isEqualTo("VIDEO")
                    .path("resolveUrl.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE")
                    .path("resolveUrl.resolvedUrl")
                    .entity(String.class)
                    .isEqualTo("https://www.youtube.com/watch?v=abc123")
                    .path("resolveUrl.title")
                    .entity(String.class)
                    .isEqualTo("Test Video")
                    .path("resolveUrl.embedUrl")
                    .entity(String.class)
                    .isEqualTo("https://www.youtube.com/embed/abc123")
                    .path("resolveUrl.embedWidth")
                    .entity(Integer.class)
                    .isEqualTo(560)
                    .path("resolveUrl.embedHeight")
                    .entity(Integer.class)
                    .isEqualTo(315);
        }

        @Test
        void duplicateUrl_returnsDuplicateMediaError() {
            PlaygroundPrincipal principal = TestConstants.principal(2L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new DuplicateMediaException("URL already exists in this game", 42L));

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://example.com/video", gameId: "1" }) {
                                ... on DuplicateMediaError {
                                  message
                                  existingGameMediaId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.message")
                    .entity(String.class)
                    .isEqualTo("URL already exists in this game")
                    .path("resolveUrl.existingGameMediaId")
                    .entity(String.class)
                    .isEqualTo("42");
        }

        @Test
        void rateLimited_returnsRateLimitedError() {
            PlaygroundPrincipal principal = TestConstants.principal(3L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new RateLimitExceededException("Rate limit exceeded", 30));

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://example.com/video", gameId: "1" }) {
                                ... on RateLimitedError {
                                  message
                                  retryAfterSeconds
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.message")
                    .entity(String.class)
                    .isEqualTo("Rate limit exceeded")
                    .path("resolveUrl.retryAfterSeconds")
                    .entity(Integer.class)
                    .isEqualTo(30);
        }

        @Test
        void ssrfBlocked_returnsUrlResolutionError() {
            PlaygroundPrincipal principal = TestConstants.principal(4L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://192.168.1.1/resource"), eq(1L), eq(principal)))
                    .thenThrow(new UrlResolutionException(
                            "SSRF blocked: private IP address", UrlResolutionErrorCode.SSRF_BLOCKED));

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://192.168.1.1/resource", gameId: "1" }) {
                                ... on UrlResolutionError {
                                  message
                                  errorCode
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.message")
                    .entity(String.class)
                    .isEqualTo("SSRF blocked: private IP address")
                    .path("resolveUrl.errorCode")
                    .entity(String.class)
                    .isEqualTo("SSRF_BLOCKED");
        }

        @Test
        void gameNotInProgress_returnsGameNotInProgressError() {
            PlaygroundPrincipal principal = TestConstants.principal(5L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new GameNotInProgressException("Game is not in progress"));

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://example.com/video", gameId: "1" }) {
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.message")
                    .entity(String.class)
                    .isEqualTo("Game is not in progress");
        }

        @Test
        void gameNotFound_returnsGameNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(6L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(99L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("game", "id", 99L));

            graphQlTester
                    .document("""
                            query {
                              resolveUrl(input: { url: "https://example.com/video", gameId: "99" }) {
                                ... on GameNotFoundError {
                                  message
                                  gameId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("resolveUrl.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("game"))
                    .path("resolveUrl.gameId")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }

    // =========================================================================
    // Mutation: addGameMediaLink
    // =========================================================================

    @Nested
    class AddGameMediaLink {

        private final UrlResolutionResult dummyResolution = new UrlResolutionResult(
                MediaType.VIDEO,
                MediaSource.YOUTUBE,
                "https://www.youtube.com/watch?v=abc123",
                "Title",
                null,
                "https://img.youtube.com/thumb.jpg",
                "https://www.youtube.com/embed/abc123",
                480,
                270);

        @Test
        void success_returnsAddGameMediaLinkResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(10L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(100L, MediaType.VIDEO);
            GameMediaGraphQLDto dto = buildGameMediaDto(100L, MediaType.VIDEO, MediaSource.YOUTUBE);

            when(gameMediaService.resolveUrl(eq("https://www.youtube.com/watch?v=abc123"), eq(1L), eq(principal)))
                    .thenReturn(dummyResolution);
            when(gameMediaService.addGameMediaLink(eq(dummyResolution), eq(1L), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://www.youtube.com/watch?v=abc123" }) {
                                ... on AddGameMediaLinkResponse {
                                  gameMedia {
                                    __typename
                                    id
                                    source
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("addGameMediaLink.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("100")
                    .path("addGameMediaLink.gameMedia.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE");
        }

        @Test
        void duplicateUrl_returnsDuplicateMediaError() {
            PlaygroundPrincipal principal = TestConstants.principal(11L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new DuplicateMediaException("URL already exists in this game", 55L));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://example.com/video" }) {
                                ... on DuplicateMediaError {
                                  message
                                  existingGameMediaId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .isEqualTo("URL already exists in this game")
                    .path("addGameMediaLink.existingGameMediaId")
                    .entity(String.class)
                    .isEqualTo("55");
        }

        @Test
        void rateLimited_returnsRateLimitedError() {
            PlaygroundPrincipal principal = TestConstants.principal(12L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new RateLimitExceededException("Too many requests", 60));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://example.com/video" }) {
                                ... on RateLimitedError {
                                  message
                                  retryAfterSeconds
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .isEqualTo("Too many requests")
                    .path("addGameMediaLink.retryAfterSeconds")
                    .entity(Integer.class)
                    .isEqualTo(60);
        }

        @Test
        void gameNotInProgress_returnsGameNotInProgressError() {
            PlaygroundPrincipal principal = TestConstants.principal(13L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(1L), eq(principal)))
                    .thenThrow(new GameNotInProgressException("Game is not in progress"));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://example.com/video" }) {
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .isEqualTo("Game is not in progress");
        }

        @Test
        void gameNotFound_returnsGameNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(14L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://example.com/video"), eq(99L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("game", "id", 99L));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "99", url: "https://example.com/video" }) {
                                ... on GameNotFoundError {
                                  message
                                  gameId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("game"))
                    .path("addGameMediaLink.gameId")
                    .entity(String.class)
                    .isEqualTo("99");
        }

        @Test
        void urlResolutionFailed_returnsUrlResolutionError() {
            PlaygroundPrincipal principal = TestConstants.principal(15L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://192.168.1.1/resource"), eq(1L), eq(principal)))
                    .thenThrow(new UrlResolutionException(
                            "SSRF blocked: private IP address", UrlResolutionErrorCode.SSRF_BLOCKED));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://192.168.1.1/resource" }) {
                                ... on UrlResolutionError {
                                  message
                                  errorCode
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .isEqualTo("SSRF blocked: private IP address")
                    .path("addGameMediaLink.errorCode")
                    .entity(String.class)
                    .isEqualTo("SSRF_BLOCKED");
        }

        @Test
        void phase2DuplicateUrl_returnsDuplicateMediaError() {
            PlaygroundPrincipal principal = TestConstants.principal(16L);
            setAuthentication(principal);

            when(gameMediaService.resolveUrl(eq("https://www.youtube.com/watch?v=abc123"), eq(1L), eq(principal)))
                    .thenReturn(dummyResolution);
            when(gameMediaService.addGameMediaLink(eq(dummyResolution), eq(1L), eq(principal)))
                    .thenThrow(new DuplicateMediaException("URL already exists in this game", 77L));

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://www.youtube.com/watch?v=abc123" }) {
                                ... on DuplicateMediaError {
                                  message
                                  existingGameMediaId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.message")
                    .entity(String.class)
                    .isEqualTo("URL already exists in this game")
                    .path("addGameMediaLink.existingGameMediaId")
                    .entity(String.class)
                    .isEqualTo("77");
        }
    }

    // =========================================================================
    // Mutation: deleteGameMedia
    // =========================================================================

    @Nested
    class DeleteGameMedia {

        @Test
        void success_returnsDeleteGameMediaResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(20L);
            setAuthentication(principal);

            graphQlTester
                    .document("""
                            mutation {
                              deleteGameMedia(input: { id: "200" }) {
                                ... on DeleteGameMediaResponse {
                                  id
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("deleteGameMedia.id")
                    .entity(String.class)
                    .isEqualTo("200");
        }

        @Test
        void notFound_returnsGameMediaNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(21L);
            setAuthentication(principal);

            doThrow(new ResourceNotFoundException("gameMedia", "id", 999L))
                    .when(gameMediaService)
                    .deleteGameMedia(eq(999L), eq(principal));

            graphQlTester
                    .document("""
                            mutation {
                              deleteGameMedia(input: { id: "999" }) {
                                ... on GameMediaNotFoundError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("deleteGameMedia.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("gameMedia"));
        }
    }

    // =========================================================================
    // Mutation: startLivestream
    // =========================================================================

    @Nested
    class StartLivestream {

        @Test
        void success_returnsStartLivestreamResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(30L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(300L, MediaType.LIVESTREAM);
            GameMediaGraphQLDto dto = buildGameMediaDto(300L, MediaType.LIVESTREAM, MediaSource.YOUTUBE);
            dto.setEmbedUrl("https://www.youtube.com/embed/live/stream123");

            when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                    .thenReturn(new StartLivestreamRequest(
                            1L,
                            MediaSource.YOUTUBE,
                            "My Livestream",
                            null,
                            "https://www.youtube.com/live/stream123",
                            "https://www.youtube.com/embed/live/stream123"));
            when(gameMediaService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              startLivestream(input: {
                                gameId: "1",
                                source: YOUTUBE,
                                title: "My Livestream",
                                url: "https://www.youtube.com/live/stream123",
                                embedUrl: "https://www.youtube.com/embed/live/stream123"
                              }) {
                                ... on StartLivestreamResponse {
                                  gameMedia {
                                    __typename
                                    id
                                    source
                                    embedUrl
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("startLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia")
                    .path("startLivestream.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("300")
                    .path("startLivestream.gameMedia.source")
                    .entity(String.class)
                    .isEqualTo("YOUTUBE");
        }

        @Test
        void gameNotInProgress_returnsGameNotInProgressError() {
            PlaygroundPrincipal principal = TestConstants.principal(31L);
            setAuthentication(principal);

            when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                    .thenReturn(new StartLivestreamRequest(
                            1L,
                            MediaSource.YOUTUBE,
                            "My Livestream",
                            null,
                            "https://www.youtube.com/live/stream123",
                            "https://www.youtube.com/embed/live/stream123"));
            when(gameMediaService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                    .thenThrow(new GameNotInProgressException("Game is not in progress"));

            graphQlTester
                    .document("""
                            mutation {
                              startLivestream(input: {
                                gameId: "1",
                                source: YOUTUBE,
                                title: "My Livestream",
                                url: "https://www.youtube.com/live/stream123",
                                embedUrl: "https://www.youtube.com/embed/live/stream123"
                              }) {
                                ... on GameNotInProgressError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("startLivestream.message")
                    .entity(String.class)
                    .isEqualTo("Game is not in progress");
        }

        @Test
        void gameNotFound_returnsGameNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(32L);
            setAuthentication(principal);

            when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                    .thenReturn(new StartLivestreamRequest(
                            99L,
                            MediaSource.YOUTUBE,
                            "My Livestream",
                            null,
                            "https://www.youtube.com/live/stream123",
                            "https://www.youtube.com/embed/live/stream123"));
            when(gameMediaService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("game", "id", 99L));

            graphQlTester
                    .document("""
                            mutation {
                              startLivestream(input: {
                                gameId: "99",
                                source: YOUTUBE,
                                title: "My Livestream",
                                url: "https://www.youtube.com/live/stream123",
                                embedUrl: "https://www.youtube.com/embed/live/stream123"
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
    }

    // =========================================================================
    // Mutation: endLivestream
    // =========================================================================

    @Nested
    class EndLivestream {

        @Test
        void success_returnsEndLivestreamResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(40L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(300L, MediaType.VIDEO);
            GameMediaGraphQLDto dto = buildGameMediaDto(300L, MediaType.VIDEO, MediaSource.YOUTUBE);

            when(gameMediaService.endLivestream(eq(300L), eq(principal))).thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              endLivestream(input: { id: "300" }) {
                                ... on EndLivestreamResponse {
                                  gameMedia {
                                    __typename
                                    id
                                    source
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("endLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("endLivestream.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("300");
        }

        @Test
        void notFound_returnsGameMediaNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(41L);
            setAuthentication(principal);

            when(gameMediaService.endLivestream(eq(999L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("gameMedia", "id", 999L));

            graphQlTester
                    .document("""
                            mutation {
                              endLivestream(input: { id: "999" }) {
                                ... on GameMediaNotFoundError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("endLivestream.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("gameMedia"));
        }
    }

    // =========================================================================
    // Mutation: updateLivestream
    // =========================================================================

    @Nested
    class UpdateLivestream {

        @Test
        void success_returnsUpdateLivestreamResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(50L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(300L, MediaType.LIVESTREAM);
            GameMediaGraphQLDto dto = buildGameMediaDto(300L, MediaType.LIVESTREAM, MediaSource.YOUTUBE);
            dto.setTitle("Updated Title");

            when(conversionService.convert(any(), eq(UpdateLivestreamRequest.class)))
                    .thenReturn(new UpdateLivestreamRequest());
            when(gameMediaService.updateLivestream(any(UpdateLivestreamRequest.class), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              updateLivestream(input: { id: "300", title: "Updated Title" }) {
                                ... on UpdateLivestreamResponse {
                                  gameMedia {
                                    __typename
                                    id
                                    title
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia")
                    .path("updateLivestream.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("300")
                    .path("updateLivestream.gameMedia.title")
                    .entity(String.class)
                    .isEqualTo("Updated Title");
        }

        @Test
        void notFound_returnsGameMediaNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(51L);
            setAuthentication(principal);

            when(conversionService.convert(any(), eq(UpdateLivestreamRequest.class)))
                    .thenReturn(new UpdateLivestreamRequest());
            when(gameMediaService.updateLivestream(any(UpdateLivestreamRequest.class), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("gameMedia", "id", 999L));

            graphQlTester
                    .document("""
                            mutation {
                              updateLivestream(input: { id: "999", title: "Updated Title" }) {
                                ... on GameMediaNotFoundError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateLivestream.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("gameMedia"));
        }
    }

    // =========================================================================
    // Mutation: livestreamHeartbeat
    // =========================================================================

    @Nested
    class LivestreamHeartbeat {

        @Test
        void success_returnsLivestreamHeartbeatResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(60L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(300L, MediaType.LIVESTREAM);
            GameMediaGraphQLDto dto = buildGameMediaDto(300L, MediaType.LIVESTREAM, MediaSource.YOUTUBE);
            dto.setEmbedUrl("https://www.youtube.com/embed/live/stream123");

            when(gameMediaService.livestreamHeartbeat(eq(300L), eq(principal))).thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              livestreamHeartbeat(input: { id: "300" }) {
                                ... on LivestreamHeartbeatResponse {
                                  gameMedia {
                                    __typename
                                    id
                                    source
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("livestreamHeartbeat.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia")
                    .path("livestreamHeartbeat.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("300");
        }

        @Test
        void notFound_returnsGameMediaNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(61L);
            setAuthentication(principal);

            when(gameMediaService.livestreamHeartbeat(eq(999L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("gameMedia", "id", 999L));

            graphQlTester
                    .document("""
                            mutation {
                              livestreamHeartbeat(input: { id: "999" }) {
                                ... on GameMediaNotFoundError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("livestreamHeartbeat.message")
                    .entity(String.class)
                    .matches(msg -> msg.contains("gameMedia"));
        }
    }

    // =========================================================================
    // SchemaMapping: Game.media connection
    // =========================================================================

    @Nested
    class GameMediaConnection {

        @Test
        void gameMediaConnection_returnsEdgesWithCorrectTypenames() {
            PlaygroundPrincipal principal = TestConstants.principal(70L);
            setAuthentication(principal);
            stubNoBlockedUsers(70L);

            // Set up the Game returned by the game query
            Game game = new Game();
            game.setId(400L);
            game.setSportType(SportType.BASKETBALL);
            game.setGameStatus(GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
            game.setVisibility(GameVisibility.PUBLIC);
            game.setStatEntryMode(StatEntryMode.OPEN);

            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(400L);
            gameDto.setSportType(SportType.BASKETBALL);
            gameDto.setGameStatus(GameStatus.IN_PROGRESS);
            gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
            gameDto.setVisibility(GameVisibility.PUBLIC);
            gameDto.setStatEntryMode(StatEntryMode.OPEN);

            when(gameService.getGameStrict(eq(400L), eq(principal))).thenReturn(game);
            when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);

            // Set up the media items returned by the Game.media SchemaMapping
            GameMedia linkMedia = buildGameMedia(401L, MediaType.LINK);
            GameMedia videoMedia = buildGameMedia(402L, MediaType.VIDEO);
            GameMedia imageMedia = buildGameMedia(403L, MediaType.IMAGE);
            GameMedia livestreamMedia = buildGameMedia(404L, MediaType.LIVESTREAM);
            Window<GameMedia> mediaWindow = Window.from(
                    List.of(linkMedia, videoMedia, imageMedia, livestreamMedia),
                    index -> ScrollPosition.keyset(),
                    false);

            GameMediaGraphQLDto linkDto = buildGameMediaDto(401L, MediaType.LINK, MediaSource.CUSTOM_URL);
            GameMediaGraphQLDto videoDto = buildGameMediaDto(402L, MediaType.VIDEO, MediaSource.YOUTUBE);
            GameMediaGraphQLDto imageDto = buildGameMediaDto(403L, MediaType.IMAGE, MediaSource.UPLOAD);
            GameMediaGraphQLDto livestreamDto = buildGameMediaDto(404L, MediaType.LIVESTREAM, MediaSource.TWITCH);
            livestreamDto.setEmbedUrl("https://player.twitch.tv/?channel=testchannel");

            when(gameMediaService.getGameMedia(eq(400L), any(), eq(principal), any()))
                    .thenReturn(mediaWindow);
            when(conversionService.convert(linkMedia, GameMediaGraphQLDto.class))
                    .thenReturn(linkDto);
            when(conversionService.convert(videoMedia, GameMediaGraphQLDto.class))
                    .thenReturn(videoDto);
            when(conversionService.convert(imageMedia, GameMediaGraphQLDto.class))
                    .thenReturn(imageDto);
            when(conversionService.convert(livestreamMedia, GameMediaGraphQLDto.class))
                    .thenReturn(livestreamDto);

            graphQlTester
                    .document("""
                            query {
                              game(id: 400) {
                                media(first: 10) {
                                  edges {
                                    node {
                                      __typename
                                      id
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
                    .path("game.media.edges[0].node.__typename")
                    .entity(String.class)
                    .isEqualTo("LinkMedia")
                    .path("game.media.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("401")
                    .path("game.media.edges[1].node.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia")
                    .path("game.media.edges[2].node.__typename")
                    .entity(String.class)
                    .isEqualTo("ImageMedia")
                    .path("game.media.edges[3].node.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia")
                    .path("game.media.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("game.media.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    // =========================================================================
    // Type resolution: __typename per MediaType
    // =========================================================================

    @Nested
    class TypeResolution {

        @Test
        void imageMedia_typenameIsImageMedia() {
            PlaygroundPrincipal principal = TestConstants.principal(80L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(501L, MediaType.IMAGE);
            GameMediaGraphQLDto dto = buildGameMediaDto(501L, MediaType.IMAGE, MediaSource.UPLOAD);

            UrlResolutionResult resolution = new UrlResolutionResult(
                    MediaType.IMAGE,
                    MediaSource.UPLOAD,
                    "https://example.com/image.jpg",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
            when(gameMediaService.resolveUrl(eq("https://example.com/image.jpg"), eq(1L), eq(principal)))
                    .thenReturn(resolution);
            when(gameMediaService.addGameMediaLink(eq(resolution), eq(1L), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://example.com/image.jpg" }) {
                                ... on AddGameMediaLinkResponse {
                                  gameMedia {
                                    __typename
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("ImageMedia");
        }

        @Test
        void videoMedia_typenameIsVideoMedia() {
            PlaygroundPrincipal principal = TestConstants.principal(81L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(502L, MediaType.VIDEO);
            GameMediaGraphQLDto dto = buildGameMediaDto(502L, MediaType.VIDEO, MediaSource.YOUTUBE);

            UrlResolutionResult resolution = new UrlResolutionResult(
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://www.youtube.com/watch?v=xyz",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
            when(gameMediaService.resolveUrl(eq("https://www.youtube.com/watch?v=xyz"), eq(1L), eq(principal)))
                    .thenReturn(resolution);
            when(gameMediaService.addGameMediaLink(eq(resolution), eq(1L), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://www.youtube.com/watch?v=xyz" }) {
                                ... on AddGameMediaLinkResponse {
                                  gameMedia {
                                    __typename
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("VideoMedia");
        }

        @Test
        void livestreamMedia_typenameIsLivestreamMedia() {
            PlaygroundPrincipal principal = TestConstants.principal(82L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(503L, MediaType.LIVESTREAM);
            GameMediaGraphQLDto dto = buildGameMediaDto(503L, MediaType.LIVESTREAM, MediaSource.TWITCH);
            dto.setEmbedUrl("https://player.twitch.tv/?channel=testchannel");

            when(gameMediaService.startLivestream(any(StartLivestreamRequest.class), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(any(), eq(StartLivestreamRequest.class)))
                    .thenReturn(new StartLivestreamRequest(
                            1L,
                            MediaSource.TWITCH,
                            "Twitch Stream",
                            null,
                            "https://www.twitch.tv/testchannel",
                            "https://player.twitch.tv/?channel=testchannel"));
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              startLivestream(input: {
                                gameId: "1",
                                source: TWITCH,
                                title: "Twitch Stream",
                                url: "https://www.twitch.tv/testchannel",
                                embedUrl: "https://player.twitch.tv/?channel=testchannel"
                              }) {
                                ... on StartLivestreamResponse {
                                  gameMedia {
                                    __typename
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("startLivestream.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LivestreamMedia");
        }

        @Test
        void linkMedia_typenameIsLinkMedia() {
            PlaygroundPrincipal principal = TestConstants.principal(83L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(504L, MediaType.LINK);
            GameMediaGraphQLDto dto = buildGameMediaDto(504L, MediaType.LINK, MediaSource.CUSTOM_URL);

            UrlResolutionResult resolution = new UrlResolutionResult(
                    MediaType.LINK,
                    MediaSource.CUSTOM_URL,
                    "https://news.example.com/article",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
            when(gameMediaService.resolveUrl(eq("https://news.example.com/article"), eq(1L), eq(principal)))
                    .thenReturn(resolution);
            when(gameMediaService.addGameMediaLink(eq(resolution), eq(1L), eq(principal)))
                    .thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document("""
                            mutation {
                              addGameMediaLink(input: { gameId: "1", url: "https://news.example.com/article" }) {
                                ... on AddGameMediaLinkResponse {
                                  gameMedia {
                                    __typename
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameMediaLink.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("LinkMedia");
        }
    }

    // =========================================================================
    // Mutation: confirmGameMediaUpload
    // =========================================================================

    @Nested
    class ConfirmGameMediaUpload {

        private static final String CONFIRM = """
                mutation {
                  confirmGameMediaUpload(input: { resourceId: "%s" }) {
                    __typename
                    ... on ConfirmGameMediaUploadResponse { gameMedia { __typename id } }
                    ... on GameNotFoundError { message gameId }
                    ... on Error { message }
                  }
                }
                """;

        @Test
        void success_returnsResponse() {
            PlaygroundPrincipal principal = TestConstants.principal(40L);
            setAuthentication(principal);

            GameMedia gameMedia = buildGameMedia(400L, MediaType.IMAGE);
            GameMediaGraphQLDto dto = buildGameMediaDto(400L, MediaType.IMAGE, MediaSource.UPLOAD);
            when(gameMediaService.confirmUploadedMedia(eq(10L), eq(principal))).thenReturn(gameMedia);
            when(conversionService.convert(gameMedia, GameMediaGraphQLDto.class))
                    .thenReturn(dto);

            graphQlTester
                    .document(CONFIRM.formatted("10"))
                    .execute()
                    .path("confirmGameMediaUpload.__typename")
                    .entity(String.class)
                    .isEqualTo("ConfirmGameMediaUploadResponse")
                    .path("confirmGameMediaUpload.gameMedia.__typename")
                    .entity(String.class)
                    .isEqualTo("ImageMedia")
                    .path("confirmGameMediaUpload.gameMedia.id")
                    .entity(String.class)
                    .isEqualTo("400");
        }

        @Test
        void resourceMissing_returnsResourceNotFoundError() {
            PlaygroundPrincipal principal = TestConstants.principal(41L);
            setAuthentication(principal);

            when(gameMediaService.confirmUploadedMedia(eq(99L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("resource_metadata", "id", 99L));

            graphQlTester
                    .document(CONFIRM.formatted("99"))
                    .execute()
                    .path("confirmGameMediaUpload.__typename")
                    .entity(String.class)
                    .isEqualTo("ResourceNotFoundError");
        }

        @Test
        void confirm_rejected_returnsUploadRejectedErrorWithReason() {
            PlaygroundPrincipal principal = TestConstants.principal(44L);
            setAuthentication(principal);

            when(gameMediaService.confirmUploadedMedia(eq(11L), eq(principal)))
                    .thenThrow(new UploadRejectedException(UploadRejectionReason.CONTENT_MISMATCH));

            graphQlTester
                    .document("""
                            mutation {
                              confirmGameMediaUpload(input: { resourceId: "11" }) {
                                __typename
                                ... on UploadRejectedError { reason }
                              }
                            }
                            """)
                    .execute()
                    .path("confirmGameMediaUpload.__typename")
                    .entity(String.class)
                    .isEqualTo("UploadRejectedError")
                    .path("confirmGameMediaUpload.reason")
                    .entity(String.class)
                    .isEqualTo("CONTENT_MISMATCH");
        }

        @Test
        void gameMissing_returnsGameNotFoundError_withGameId() {
            PlaygroundPrincipal principal = TestConstants.principal(42L);
            setAuthentication(principal);

            when(gameMediaService.confirmUploadedMedia(eq(10L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("game", "id", 5L));

            graphQlTester
                    .document(CONFIRM.formatted("10"))
                    .execute()
                    .path("confirmGameMediaUpload.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotFoundError")
                    .path("confirmGameMediaUpload.gameId")
                    .entity(String.class)
                    .isEqualTo("5");
        }

        @Test
        void notInProgress_returnsGameNotInProgressError() {
            PlaygroundPrincipal principal = TestConstants.principal(43L);
            setAuthentication(principal);

            when(gameMediaService.confirmUploadedMedia(eq(10L), eq(principal)))
                    .thenThrow(new GameNotInProgressException("Current status: SCHEDULED"));

            graphQlTester
                    .document(CONFIRM.formatted("10"))
                    .execute()
                    .path("confirmGameMediaUpload.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotInProgressError")
                    .path("confirmGameMediaUpload.message")
                    .entity(String.class)
                    .isEqualTo("Current status: SCHEDULED");
        }

        @Test
        void accessDenied_isTopLevelForbidden() {
            PlaygroundPrincipal principal = TestConstants.principal(44L);
            setAuthentication(principal);

            when(gameMediaService.confirmUploadedMedia(eq(10L), eq(principal)))
                    .thenThrow(new AccessDeniedException("User cannot CREATE on game_media"));

            graphQlTester
                    .document(CONFIRM.formatted("10"))
                    .execute()
                    .errors()
                    .expect(error -> error.getErrorType() != null
                            && "FORBIDDEN".equals(error.getErrorType().toString()));
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private GameMedia buildGameMedia(Long id, MediaType type) {
        GameMedia gameMedia = new GameMedia();
        gameMedia.setId(id);
        gameMedia.setType(type);
        return gameMedia;
    }

    private GameMediaGraphQLDto buildGameMediaDto(Long id, MediaType type, MediaSource source) {
        GameMediaGraphQLDto dto = new GameMediaGraphQLDto();
        dto.setId(id);
        dto.setType(type);
        dto.setSource(source);
        dto.setUrl("https://example.com/media/" + id);
        dto.setCreatedAt(Instant.parse("2026-03-09T10:00:00Z"));
        return dto;
    }
}
