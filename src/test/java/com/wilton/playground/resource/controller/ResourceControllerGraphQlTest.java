package com.wilton.playground.resource.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(ResourceController.class)
class ResourceControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private ResourceService resourceService;

    @MockitoBean
    private ConversionService conversionService;

    @Test
    void requestUpload_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        PresignedUrlResponse presignedUrlResponse =
                new PresignedUrlResponse("https://s3.example.com/upload", List.of(), "uploads/photo.jpg", 42L);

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
    void requestUpload_returnsUploadHeaders() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        when(resourceService.requestUpload(any(), eq(principal)))
                .thenReturn(new PresignedUrlResponse(
                        "https://s3.example.com/upload",
                        List.of(new UploadHeader("content-type", "image/jpeg"), new UploadHeader("if-none-match", "*")),
                        "uploads/photo.jpg",
                        42L));

        graphQlTester
                .document(requestUploadDocument(
                        "gameMedia: { gameId: 1 }", "... on RequestUploadResponse { uploadHeaders { name value } }"))
                .execute()
                .path("requestUpload.uploadHeaders[0].name")
                .entity(String.class)
                .isEqualTo("content-type")
                .path("requestUpload.uploadHeaders[0].value")
                .entity(String.class)
                .isEqualTo("image/jpeg")
                .path("requestUpload.uploadHeaders[1].name")
                .entity(String.class)
                .isEqualTo("if-none-match")
                .path("requestUpload.uploadHeaders[1].value")
                .entity(String.class)
                .isEqualTo("*");
    }

    private static String requestUploadDocument(String contextLiteral, String selection) {
        return """
                mutation {
                  requestUpload(input: {
                    filename: "photo.jpg"
                    mimeType: "image/jpeg"
                    size: 1024
                    context: { %s }
                  }) {
                    __typename
                    %s
                  }
                }
                """.formatted(contextLiteral, selection);
    }

    private void assertRequestTargets(String contextLiteral, UploadPurpose purpose, Long targetId) {
        var principal = TestConstants.principal(8L);
        setAuthentication(principal);
        when(resourceService.requestUpload(any(), eq(principal)))
                .thenReturn(new PresignedUrlResponse("https://s3.example.com/upload", List.of(), "uploads/x", 7L));

        graphQlTester
                .document(requestUploadDocument(contextLiteral, ""))
                .execute()
                .path("requestUpload.__typename")
                .entity(String.class)
                .isEqualTo("RequestUploadResponse");

        ArgumentCaptor<RequestUploadRequest> captor = ArgumentCaptor.forClass(RequestUploadRequest.class);
        verify(resourceService).requestUpload(captor.capture(), eq(principal));
        assertThat(captor.getValue().purpose()).isEqualTo(purpose);
        assertThat(captor.getValue().targetId()).isEqualTo(targetId);
    }

    @Test
    void requestUpload_userProfilePicture_targetsThePrincipal() {
        assertRequestTargets("userProfilePicture: { placeholder: false }", UploadPurpose.USER_PROFILE_PICTURE, 8L);
    }

    @Test
    void requestUpload_gameMedia_targetsTheGame() {
        assertRequestTargets("gameMedia: { gameId: 5 }", UploadPurpose.GAME_MEDIA, 5L);
    }

    @Test
    void requestUpload_chatMedia_targetsTheRoom() {
        assertRequestTargets("chatMedia: { chatRoomId: 6 }", UploadPurpose.CHAT_MEDIA, 6L);
    }

    @Test
    void requestUpload_twoContextArms_rejectedBeforeTheResolver() {
        setAuthentication(TestConstants.principal(2L));

        graphQlTester
                .document(requestUploadDocument("gameMedia: { gameId: 1 }, chatMedia: { chatRoomId: 2 }", ""))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getMessage()).contains("Exactly one key")));

        verify(resourceService, never()).requestUpload(any(), any());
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
                .thenReturn(new PresignedUrlResponse("https://s3.example.com/upload", List.of(), "uploads/x", 7L));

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
                          }
                        }
                        """)
                .execute()
                .path("deleteResource.id")
                .entity(String.class)
                .isEqualTo("20");
    }
}
