package com.wilton.playground.resource.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.GameController;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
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
    private GameCapabilityService gameCapabilityService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    // =========================================================================
    // Mutation: requestUpload
    // =========================================================================

    @Test
    void requestUpload_returnsResponse() {
        var principal = TestConstants.principal(1L);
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
        var principal = TestConstants.principal(2L);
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

    private void assertRequestUploadBadRequest(String filename, String mimeType, long size) {
        setAuthentication(TestConstants.principal(2L));

        graphQlTester
                .document("""
                        mutation($input: RequestUploadInput!) {
                          requestUpload(input: $input) {
                            ... on RequestUploadResponse {
                              resourceId
                            }
                          }
                        }
                        """)
                .variable(
                        "input",
                        Map.of(
                                "filename",
                                filename,
                                "mimeType",
                                mimeType,
                                "size",
                                size,
                                "context",
                                Map.of("gameMedia", Map.of("gameId", 1))))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("requestUpload")
                .pathDoesNotExist();
        verify(resourceService, never()).requestUpload(any(), any());
    }

    @Test
    void requestUpload_filename256_badRequest() {
        assertRequestUploadBadRequest("a".repeat(256), "image/jpeg", 1024);
    }

    @Test
    void requestUpload_mimeType128_badRequest() {
        assertRequestUploadBadRequest("photo.jpg", "a".repeat(128), 1024);
    }

    @Test
    void requestUpload_sizeZero_badRequest() {
        assertRequestUploadBadRequest("photo.jpg", "image/jpeg", 0);
    }

    @Test
    void requestUpload_sizeNegative_badRequest() {
        assertRequestUploadBadRequest("photo.jpg", "image/jpeg", -1);
    }

    @Test
    void requestUpload_blankFilename_badRequest() {
        assertRequestUploadBadRequest("   ", "image/jpeg", 1024);
    }

    @Test
    void requestUpload_boundaryValues_ok() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        when(resourceService.requestUpload(any(), eq(principal)))
                .thenReturn(new PresignedUrlResponse("https://s3.example.com/upload", "uploads/x", 7L));

        graphQlTester
                .document("""
                        mutation($input: RequestUploadInput!) {
                          requestUpload(input: $input) {
                            ... on RequestUploadResponse {
                              resourceId
                            }
                          }
                        }
                        """)
                .variable(
                        "input",
                        Map.of(
                                "filename",
                                "a".repeat(255),
                                "mimeType",
                                "a".repeat(127),
                                "size",
                                1,
                                "context",
                                Map.of("gameMedia", Map.of("gameId", 1))))
                .execute()
                .path("requestUpload.resourceId")
                .entity(String.class)
                .isEqualTo("7");
    }

    // =========================================================================
    // Mutation: confirmUpload
    // =========================================================================

    @Test
    void confirmUpload_returnsResponse() {
        var principal = TestConstants.principal(3L);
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
                        resourceMetadata, com.wilton.playground.resource.controller.dto.ResourceGraphQLDto.class))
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
        var principal = TestConstants.principal(4L);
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
        var principal = TestConstants.principal(5L);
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
        var principal = TestConstants.principal(6L);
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

}
