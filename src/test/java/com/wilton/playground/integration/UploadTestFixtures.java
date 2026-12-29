package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.service.impl.PhotoFixtures;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * Shared upload seeding for integration tests: stubs the mocked S3 beans from
 * {@link AbstractIntegrationTest}, drives {@code requestUpload} through GraphQL, and reads
 * {@code resource_metadata} rows back over JDBC. The S3 mocks reset after each test, so stub in
 * {@code @BeforeEach}.
 */
final class UploadTestFixtures {

    static final Map<String, Object> REFUSED =
            Map.of("__typename", "RefusedError", "message", "This can't be done now");
    static final Map<String, Object> INPUT = Map.of("__typename", "InputError", "message", "Check what you entered");

    private static final String INCOMING = "incoming/";
    private static final String BUCKET_URL = "https://bucket.test/";
    private static final String E_TAG = "\"e1\"";

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final JdbcTemplate jdbcTemplate;
    private final Map<String, byte[]> stored = new ConcurrentHashMap<>();
    private final Set<String> awaited = ConcurrentHashMap.newKeySet();
    private final List<String> callsInsideATransaction = new CopyOnWriteArrayList<>();
    private final AtomicReference<Runnable> beforeNextLook = new AtomicReference<>();
    private volatile byte[] arriving;
    private boolean storageStubbed;

    UploadTestFixtures(S3Client s3Client, S3Presigner s3Presigner, JdbcTemplate jdbcTemplate) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.jdbcTemplate = jdbcTemplate;
    }

    void stubPresign() {
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenAnswer(invocation -> {
            PutObjectRequest put =
                    invocation.<PutObjectPresignRequest>getArgument(0).putObjectRequest();
            awaited.add(put.key());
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

    void stubObjectPresent() {
        stubPhoto(FileFormat.PNG, 1024);
    }

    void stubPhoto(FileFormat format, long size) {
        stubArrivingFile(PhotoFixtures.ofSize(format, size));
    }

    void stubStoredObject(byte[] start, int size) {
        stubArrivingFile(Arrays.copyOf(start, size));
    }

    void stubObjectMissing() {
        stubArrivingFile(null);
    }

    /**
     * Storage in memory. Every requested upload has the content {@code file}, or has not arrived if it is null. Stubs
     * the storage only once: a deletion after a commit may be calling it from another thread, which breaks a stubbing
     * in progress.
     */
    void stubArrivingFile(byte[] file) {
        arriving = file;
        if (!storageStubbed) {
            storageStubbed = true;
            stubStorage();
        }
    }

    void beforeTheNextLookAtAFile(Runnable step) {
        beforeNextLook.set(step);
    }

    private void stubStorage() {
        doAnswer(invocation -> {
                    Runnable step = beforeNextLook.getAndSet(null);
                    if (step != null) {
                        step.run();
                    }
                    byte[] object = object(
                            "head", invocation.<HeadObjectRequest>getArgument(0).key());
                    return HeadObjectResponse.builder()
                            .contentLength((long) object.length)
                            .eTag(E_TAG)
                            .build();
                })
                .when(s3Client)
                .headObject(any(HeadObjectRequest.class));
        doAnswer(invocation -> {
                    GetObjectRequest get = invocation.getArgument(0);
                    assertThat(get.ifMatch()).isEqualTo(E_TAG);
                    byte[] object = object("read the start", get.key());
                    return ResponseBytes.fromByteArray(
                            GetObjectResponse.builder().build(),
                            Arrays.copyOf(object, Math.min(object.length, 8 * 1024)));
                })
                .when(s3Client)
                .getObjectAsBytes(any(GetObjectRequest.class));
        doAnswer(invocation -> {
                    GetObjectRequest get = invocation.getArgument(0);
                    assertThat(get.ifMatch()).isEqualTo(E_TAG);
                    Files.write(
                            invocation.<Path>getArgument(1), object("read", get.key()), StandardOpenOption.CREATE_NEW);
                    return GetObjectResponse.builder().build();
                })
                .when(s3Client)
                .getObject(any(GetObjectRequest.class), any(Path.class));
        stubStoring();
        doAnswer(invocation -> {
                    CopyObjectRequest copy = invocation.getArgument(0);
                    assertThat(copy.copySourceIfMatch()).isEqualTo(E_TAG);
                    stored.put(copy.destinationKey(), object("copy", copy.sourceKey()));
                    return CopyObjectResponse.builder().build();
                })
                .when(s3Client)
                .copyObject(any(CopyObjectRequest.class));
        doAnswer(invocation -> {
                    String key = invocation.<DeleteObjectRequest>getArgument(0).key();
                    stored.remove(key);
                    awaited.remove(key);
                    return DeleteObjectResponse.builder().build();
                })
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenAnswer(invocation -> {
            GetObjectRequest get =
                    invocation.<GetObjectPresignRequest>getArgument(0).getObjectRequest();
            PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
            when(presigned.url())
                    .thenReturn(URI.create(BUCKET_URL + get.key() + "?name="
                                    + URLEncoder.encode(get.responseContentDisposition(), StandardCharsets.UTF_8))
                            .toURL());
            return presigned;
        });
    }

    void stubStoring() {
        doAnswer(invocation -> {
                    noteTransaction("store");
                    stored.put(
                            invocation.<PutObjectRequest>getArgument(0).key(),
                            Files.readAllBytes(invocation.<Path>getArgument(1)));
                    return PutObjectResponse.builder().build();
                })
                .when(s3Client)
                .putObject(any(PutObjectRequest.class), any(Path.class));
    }

    private byte[] object(String call, String key) {
        noteTransaction(call);
        byte[] object = stored.get(key);
        if (object == null && awaited.contains(key)) {
            object = arriving;
        }
        if (object == null) {
            throw NoSuchKeyException.builder()
                    .statusCode(404)
                    .message("missing")
                    .build();
        }
        return object;
    }

    private void noteTransaction(String call) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            callsInsideATransaction.add(call);
        }
    }

    List<String> callsInsideATransaction() {
        return callsInsideATransaction;
    }

    Set<String> storedKeys() {
        Set<String> keys = new HashSet<>(stored.keySet());
        if (arriving != null) {
            keys.addAll(awaited);
        }
        return keys;
    }

    byte[] open(String link) {
        assertThat(link).startsWith(BUCKET_URL);
        return object("open", link.substring(BUCKET_URL.length(), link.indexOf('?')));
    }

    static String incoming(String key) {
        return INCOMING + key;
    }

    static DeleteObjectRequest aStoredFile() {
        return argThat((DeleteObjectRequest request) -> removesAStoredFile(request));
    }

    static boolean removesAStoredFile(DeleteObjectRequest request) {
        return !request.key().startsWith(INCOMING);
    }

    String requestUpload(HttpGraphQlTester t, String contextLiteral, String mimeType) {
        return requestUpload(t, contextLiteral, mimeType, 1024);
    }

    String requestUpload(HttpGraphQlTester t, String contextLiteral, String mimeType, int size) {
        return t.document("""
                        mutation {
                          requestUpload(input: { mimeType: "%s", size: %d, context: { %s } }) {
                            ... on RequestUploadResponse { resourceId }
                          }
                        }
                        """.formatted(mimeType, size, contextLiteral))
                .execute()
                .path("requestUpload.resourceId")
                .entity(String.class)
                .get();
    }

    String seedPendingUpload(String purpose, Long ownerEntityId, Long uploaderId, FileFormat format) {
        String key = UUID.randomUUID().toString();
        awaited.add(incoming(key));
        Long id = jdbcTemplate.queryForObject(
                """
                insert into resource_metadata
                    (purpose, owner_entity_id, user_id, created_by, key, size, format, resource_status,
                     created_date)
                values (?, ?, ?, ?, ?, 1024, ?, 'REQUESTED', now())
                returning id
                """, Long.class, purpose, ownerEntityId, uploaderId, uploaderId, key, format.name());
        return String.valueOf(id);
    }

    String typename(HttpGraphQlTester t, String field, String inputLiteral) {
        return t.document("mutation { %s(input: { %s }) { __typename } }".formatted(field, inputLiteral))
                .execute()
                .errors()
                .verify()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    Map<String, Object> confirmedPicture(HttpGraphQlTester t, String resourceId) {
        return confirmation(
                t,
                "confirmUpload",
                resourceId,
                "ConfirmUploadResponse { resource { __typename id size mimeType downloadUrl createdDate } }");
    }

    Map<String, Object> confirmedGameMedia(HttpGraphQlTester t, String resourceId) {
        return confirmation(
                t,
                "confirmGameMediaUpload",
                resourceId,
                "ConfirmGameMediaUploadResponse { gameMedia { __typename id url } }");
    }

    private static Map<String, Object> confirmation(
            HttpGraphQlTester t, String field, String resourceId, String answer) {
        return t.document("mutation { %s(input: { resourceId: %s }) { __typename ... on %s ... on Error { message } } }"
                        .formatted(field, resourceId, answer))
                .execute()
                .errors()
                .verify()
                .path(field)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    void assertInternalError(HttpGraphQlTester t, String field, String inputLiteral) {
        t.document("mutation { %s(input: { %s }) { __typename } }".formatted(field, inputLiteral))
                .execute()
                .errors()
                .expect(error -> "INTERNAL_ERROR".equals(String.valueOf(error.getErrorType())))
                .verify();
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

    String format(String resourceId) {
        return column("format", resourceId, String.class);
    }

    String key(String resourceId) {
        return column("key", resourceId, String.class);
    }

    private <T> T column(String column, String resourceId, Class<T> type) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from resource_metadata where id = ?", type, Long.valueOf(resourceId));
    }
}
