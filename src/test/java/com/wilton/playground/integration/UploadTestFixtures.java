package com.wilton.playground.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * Shared upload seeding for integration tests: stubs the mocked S3 beans from
 * {@link AbstractIntegrationTest}, drives {@code requestUpload} through GraphQL, and reads
 * {@code resource_metadata} rows back over JDBC. The S3 mocks reset after each test, so stub in
 * {@code @BeforeEach}.
 */
final class UploadTestFixtures {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final JdbcTemplate jdbcTemplate;

    UploadTestFixtures(S3Client s3Client, S3Presigner s3Presigner, JdbcTemplate jdbcTemplate) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * {@code presignPutObject} returns a request whose URL is {@code https://bucket.test/put} and whose signed
     * headers echo the request's {@code content-type} and {@code content-length}, plus {@code host} and
     * {@code if-none-match: *}, as the real presigner signs them.
     */
    void stubPresign() {
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenAnswer(invocation -> {
            PutObjectRequest put =
                    invocation.<PutObjectPresignRequest>getArgument(0).putObjectRequest();
            PresignedPutObjectRequest presigned = mock(PresignedPutObjectRequest.class);
            try {
                when(presigned.url())
                        .thenReturn(URI.create("https://bucket.test/put").toURL());
            } catch (MalformedURLException e) {
                throw new IllegalStateException(e);
            }
            when(presigned.signedHeaders())
                    .thenReturn(Map.of(
                            "content-type", List.of(put.contentType()),
                            "content-length", List.of(String.valueOf(put.contentLength())),
                            "host", List.of("bucket.test"),
                            "if-none-match", List.of("*")));
            return presigned;
        });
    }

    /** The stored object is a PNG of the fixtures' declared size, matching the {@code image/png} they declare. */
    void stubObjectPresent() {
        stubStoredObject(SniffFixtures.png(), 1024);
    }

    /**
     * HEAD reports {@code size} bytes with a fixed ETag and the ranged GET returns {@code prefix}. Uses
     * {@code doReturn} so it can replace a throwing stub.
     */
    void stubStoredObject(byte[] prefix, long size) {
        doReturn(HeadObjectResponse.builder().contentLength(size).eTag("\"e1\"").build())
                .when(s3Client)
                .headObject(any(HeadObjectRequest.class));
        doReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), prefix))
                .when(s3Client)
                .getObjectAsBytes(any(GetObjectRequest.class));
    }

    /** HEAD answers 404, as S3 does for an object that was never uploaded. */
    void stubObjectMissing() {
        doThrow(NoSuchKeyException.builder().statusCode(404).message("missing").build())
                .when(s3Client)
                .headObject(any(HeadObjectRequest.class));
    }

    /**
     * Requests an upload of {@code f.bin} (1024 bytes) and returns its {@code resourceId}.
     *
     * @param contextLiteral the body of the {@code context} one-of, e.g. {@code gameMedia: { gameId: 5 }}
     */
    String requestUpload(HttpGraphQlTester t, String contextLiteral, String mimeType) {
        return t.document("""
                        mutation {
                          requestUpload(input: {
                            filename: "f.bin", mimeType: "%s", size: 1024, context: { %s }
                          }) {
                            ... on RequestUploadResponse { resourceId }
                          }
                        }
                        """.formatted(mimeType, contextLiteral))
                .execute()
                .path("requestUpload.resourceId")
                .entity(String.class)
                .get();
    }

    /**
     * Inserts a REQUESTED row without going through {@code requestUpload} and returns its id. For confirm-path
     * tests of a row that lost access after the request, which {@code requestUpload} itself now refuses.
     */
    String seedPendingUpload(String purpose, Long ownerEntityId, Long uploaderId, String mimeType) {
        Long id = jdbcTemplate.queryForObject(
                """
                insert into resource_metadata
                    (purpose, owner_entity_id, user_id, created_by, filename, key, size, mime_type, resource_status,
                     created_date)
                values (?, ?, ?, ?, 'f.png', ?, 1024, ?, 'REQUESTED', now())
                returning id
                """,
                Long.class,
                purpose,
                ownerEntityId,
                uploaderId,
                uploaderId,
                UUID.randomUUID().toString(),
                mimeType);
        return String.valueOf(id);
    }

    /**
     * Executes {@code mutation { <field>(input: { <inputLiteral> }) { __typename } }}, fails on any
     * top-level error, and returns the result's {@code __typename}.
     */
    String typename(HttpGraphQlTester t, String field, String inputLiteral) {
        return t.document("mutation { %s(input: { %s }) { __typename } }".formatted(field, inputLiteral))
                .execute()
                .errors()
                .verify()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    /**
     * Executes {@code mutation { <field>(input: { <inputLiteral> }) { ... on UploadRejectedError { reason } } }},
     * fails on any top-level error, and returns the rejection {@code reason}.
     */
    String rejectionReason(HttpGraphQlTester t, String field, String inputLiteral) {
        return t.document("mutation { %s(input: { %s }) { ... on UploadRejectedError { reason } } }"
                        .formatted(field, inputLiteral))
                .execute()
                .errors()
                .verify()
                .path(field + ".reason")
                .entity(String.class)
                .get();
    }

    /**
     * Executes {@code mutation { <field>(input: { <inputLiteral> }) { ... on Error { message } } }}, fails on any
     * top-level error, and returns the error's {@code message}.
     */
    String errorMessage(HttpGraphQlTester t, String field, String inputLiteral) {
        return t.document("mutation { %s(input: { %s }) { ... on Error { message } } }".formatted(field, inputLiteral))
                .execute()
                .errors()
                .verify()
                .path(field + ".message")
                .entity(String.class)
                .get();
    }

    String status(String resourceId) {
        return column("resource_status", resourceId, String.class);
    }

    String purpose(String resourceId) {
        return column("purpose", resourceId, String.class);
    }

    Long ownerEntityId(String resourceId) {
        return column("owner_entity_id", resourceId, Long.class);
    }

    String key(String resourceId) {
        return column("key", resourceId, String.class);
    }

    String filename(String resourceId) {
        return column("filename", resourceId, String.class);
    }

    private <T> T column(String column, String resourceId, Class<T> type) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from resource_metadata where id = ?", type, Long.valueOf(resourceId));
    }
}
