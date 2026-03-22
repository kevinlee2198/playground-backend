package com.wilton.playground.common.file.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.file.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.common.file.service.dto.PresignedUrlResponse;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.GameController;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({ResourceController.class, GameController.class})
class ResourceControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private ResourceService resourceService;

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
    // Mutation: requestUpload
    // =========================================================================

    @Test
    void requestUpload_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        PresignedUrlResponse presignedUrlResponse =
                new PresignedUrlResponse("https://s3.example.com/upload", "uploads/photo.jpg", 42L);

        when(resourceService.requestUpload(any(), eq(principal))).thenReturn(presignedUrlResponse);

        graphQlTester
                .document("""
                        mutation {
                          requestUpload(input: {
                            filename: "photo.jpg"
                            mimeType: "image/jpeg"
                            size: 1024
                            context: { gameMedia: { gameId: 1 } }
                          }) {
                            ... on RequestUploadResponse {
                              uploadUrl
                              resourceId
                            }
                            ... on InvalidUploadContextError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("requestUpload.uploadUrl")
                .entity(String.class)
                .isEqualTo("https://s3.example.com/upload")
                .path("requestUpload.resourceId")
                .entity(String.class)
                .isEqualTo("42");
    }

    @Test
    void requestUpload_returnsError_whenServiceThrowsIllegalArgument() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        when(resourceService.requestUpload(any(), eq(principal)))
                .thenThrow(new IllegalArgumentException("Invalid upload context"));

        graphQlTester
                .document("""
                        mutation {
                          requestUpload(input: {
                            filename: "photo.jpg"
                            mimeType: "image/jpeg"
                            size: 1024
                            context: { gameMedia: { gameId: 1 } }
                          }) {
                            ... on RequestUploadResponse {
                              uploadUrl
                              resourceId
                            }
                            ... on InvalidUploadContextError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("requestUpload.message")
                .entity(String.class)
                .isEqualTo("Invalid upload context");
    }

    // =========================================================================
    // Mutation: confirmUpload
    // =========================================================================

    @Test
    void confirmUpload_returnsResponse() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        ResourceMetadata resourceMetadata = new ResourceMetadata();
        resourceMetadata.setId(10L);
        resourceMetadata.setFilename("photo.jpg");

        ImageResourceGraphQLDto imageDto = new ImageResourceGraphQLDto();
        imageDto.setId(10L);
        imageDto.setFilename("photo.jpg");
        imageDto.setWidth(1920);
        imageDto.setHeight(1080);

        when(resourceService.confirmUpload(eq(10L), eq(principal))).thenReturn(resourceMetadata);
        when(conversionService.convert(
                        resourceMetadata, com.wilton.playground.common.file.controller.dto.ResourceGraphQLDto.class))
                .thenReturn(imageDto);

        graphQlTester
                .document("""
                        mutation {
                          confirmUpload(input: { resourceId: 10 }) {
                            ... on ConfirmUploadResponse {
                              resource {
                                ... on ImageResource {
                                  id
                                  filename
                                  width
                                  height
                                }
                              }
                            }
                            ... on ResourceNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("confirmUpload.resource.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("confirmUpload.resource.filename")
                .entity(String.class)
                .isEqualTo("photo.jpg")
                .path("confirmUpload.resource.width")
                .entity(Integer.class)
                .isEqualTo(1920)
                .path("confirmUpload.resource.height")
                .entity(Integer.class)
                .isEqualTo(1080);
    }

    @Test
    void confirmUpload_returnsError_whenNotFound() {
        var principal = createPrincipal("user-4");
        setAuthentication(principal);

        when(resourceService.confirmUpload(eq(99L), eq(principal)))
                .thenThrow(new ResourceNotFoundException("resource", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          confirmUpload(input: { resourceId: 99 }) {
                            ... on ConfirmUploadResponse {
                              resource {
                                ... on ImageResource {
                                  id
                                }
                              }
                            }
                            ... on ResourceNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("confirmUpload.message")
                .entity(String.class)
                .matches(msg -> msg.contains("resource"));
    }

    // =========================================================================
    // Mutation: deleteResource
    // =========================================================================

    @Test
    void deleteResource_returnsResponse() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        graphQlTester
                .document("""
                        mutation {
                          deleteResource(input: { resourceId: 20 }) {
                            ... on DeleteResourceResponse {
                              id
                            }
                            ... on ResourceNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("deleteResource.id")
                .entity(String.class)
                .isEqualTo("20");
    }

    @Test
    void deleteResource_returnsError_whenNotFound() {
        var principal = createPrincipal("user-6");
        setAuthentication(principal);

        doThrow(new ResourceNotFoundException("resource", "id", 77L))
                .when(resourceService)
                .deleteResource(eq(77L), eq(principal));

        graphQlTester
                .document("""
                        mutation {
                          deleteResource(input: { resourceId: 77 }) {
                            ... on DeleteResourceResponse {
                              id
                            }
                            ... on ResourceNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("deleteResource.message")
                .entity(String.class)
                .matches(msg -> msg.contains("resource"));
    }

    // =========================================================================
    // SchemaMapping: Game.media
    // =========================================================================

    @Test
    void gameMedia_returnsPaginatedResults() {
        var principal = createPrincipal("user-7");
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

        ResourceMetadata resourceMetadata = new ResourceMetadata();
        resourceMetadata.setId(100L);
        resourceMetadata.setFilename("game-photo.jpg");

        ImageResourceGraphQLDto imageDto = new ImageResourceGraphQLDto();
        imageDto.setId(100L);
        imageDto.setFilename("game-photo.jpg");
        imageDto.setWidth(800);
        imageDto.setHeight(600);

        Window<ResourceMetadata> resourceWindow = Window.from(List.of(resourceMetadata), ScrollPosition::offset, false);

        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(resourceService.getGameMedia(eq(1L), any(), eq(principal), any())).thenReturn(resourceWindow);
        when(conversionService.convert(
                        resourceMetadata, com.wilton.playground.common.file.controller.dto.ResourceGraphQLDto.class))
                .thenReturn(imageDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            id
                            media(first: 10) {
                              edges {
                                node {
                                  ... on ImageResource {
                                    id
                                    filename
                                    width
                                    height
                                  }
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
                .path("game.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("game.media.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("100")
                .path("game.media.edges[0].node.filename")
                .entity(String.class)
                .isEqualTo("game-photo.jpg")
                .path("game.media.edges[0].node.width")
                .entity(Integer.class)
                .isEqualTo(800)
                .path("game.media.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }
}
