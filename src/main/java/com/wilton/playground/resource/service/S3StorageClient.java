package com.wilton.playground.resource.service;

import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.StoredObject;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.time.Duration;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.awscore.AwsRequestOverrideConfiguration;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Component
public class S3StorageClient {
    /** A per-request time budget: one attempt may take {@code attempt}, all retries together {@code call}. */
    record Budget(Duration attempt, Duration call) {
        Consumer<AwsRequestOverrideConfiguration.Builder> asOverride() {
            return o -> o.apiCallAttemptTimeout(attempt).apiCallTimeout(call);
        }
    }

    /** S3 calls made while the confirm holds the pending row lock: at most 3 x 2 s, under the 10 s lock_timeout. */
    static final Budget CONFIRM = new Budget(Duration.ofSeconds(1), Duration.ofSeconds(2));
    /** Deletes after the transaction commits: no lock is held, but the request thread waits. */
    static final Budget AFTER_COMMIT = new Budget(Duration.ofSeconds(2), Duration.ofSeconds(5));
    /** The nightly batch delete, which holds its batch's row locks during the call. */
    static final Budget CLEANUP = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(8));

    private static final Set<String> BROWSER_SET_HEADERS = Set.of("host", "content-length");

    private final S3Client s3Client;
    private final S3Presigner presigner;
    private final ResourceStorageProperties.S3 s3Properties;

    @Autowired
    public S3StorageClient(
            S3Client s3Client, S3Presigner presigner, PlaygroundConfigurationProperties configProperties) {
        this.s3Client = s3Client;
        this.presigner = presigner;
        this.s3Properties = configProperties.getStorage().getS3();
    }

    /**
     * Presigns a write-once PUT for exactly {@code contentLength} bytes of {@code mimeType}. The signature covers
     * {@code Content-Length} and {@code If-None-Match: *}, so S3 refuses a different size and an overwrite.
     * The returned headers are the signed ones the browser must send, minus {@code host} and
     * {@code content-length}, which a browser sets itself.
     */
    public PresignedUpload presignUpload(String key, String mimeType, long contentLength) {
        PutObjectRequest objectRequest = PutObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .contentType(mimeType)
                .contentLength(contentLength)
                .ifNoneMatch("*")
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .putObjectRequest(objectRequest)
                .signatureDuration(s3Properties.getPresignDuration())
                .build();

        PresignedPutObjectRequest presigned = presigner.presignPutObject(presignRequest);
        List<UploadHeader> headers = presigned.signedHeaders().entrySet().stream()
                .filter(header -> !BROWSER_SET_HEADERS.contains(header.getKey()))
                .map(header -> new UploadHeader(header.getKey(), String.join(",", header.getValue())))
                .sorted(Comparator.comparing(UploadHeader::name))
                .toList();
        return new PresignedUpload(presigned.url().toString(), headers);
    }

    /**
     * Presigns a GET that S3 answers with the given {@code Content-Type} and {@code Content-Disposition}, whatever
     * the object was stored with. Both are signed into the query string.
     */
    public String generatePresignedDownloadUrl(String key, String contentType, String contentDisposition) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .responseContentType(contentType)
                .responseContentDisposition(contentDisposition)
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .getObjectRequest(getObjectRequest)
                .signatureDuration(s3Properties.getPresignDuration())
                .build();

        return presigner.presignGetObject(presignRequest).url().toString();
    }

    /**
     * HEADs the object. Empty when S3 answers 404; rethrows any other {@link S3Exception}, such as 403, so a
     * misconfiguration is not mistaken for a missing upload.
     */
    public Optional<StoredObject> head(String key) {
        try {
            HeadObjectResponse response = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(s3Properties.getBucketName())
                    .key(key)
                    .overrideConfiguration(CONFIRM.asOverride())
                    .build());
            return Optional.of(new StoredObject(response.contentLength(), response.eTag()));
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * Reads the first {@code bytes} bytes of the object, but only if its ETag is still {@code eTag}, so the bytes
     * read are the bytes {@link #head} described. If the object changed or vanished after the HEAD, S3 answers 412
     * or 404; that propagates as a server fault and the confirm can be retried.
     */
    public byte[] readPrefix(String key, String eTag, int bytes) {
        return s3Client.getObjectAsBytes(GetObjectRequest.builder()
                        .bucket(s3Properties.getBucketName())
                        .key(key)
                        .range("bytes=0-" + (bytes - 1))
                        .ifMatch(eTag)
                        .overrideConfiguration(CONFIRM.asOverride())
                        .build())
                .asByteArrayUnsafe();
    }

    /** Deletes an object that failed verification, while the confirm still holds its row lock. */
    public void deleteRejectedObject(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .overrideConfiguration(CONFIRM.asOverride())
                .build());
    }

    public void deleteObject(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .overrideConfiguration(AFTER_COMMIT.asOverride())
                .build());
    }

    /**
     * Batch-deletes the objects. S3 answers 200 with a per-key error list when some deletes fail, so the caller must
     * check the returned outcome; a thrown {@link S3Exception} means the whole call failed.
     */
    public DeleteOutcome deleteObjects(List<String> keys) {
        if (keys.isEmpty()) {
            return new DeleteOutcome(Set.of(), Set.of());
        }
        List<ObjectIdentifier> objectIds = keys.stream()
                .map(k -> ObjectIdentifier.builder().key(k).build())
                .toList();

        DeleteObjectsResponse response = s3Client.deleteObjects(DeleteObjectsRequest.builder()
                .bucket(s3Properties.getBucketName())
                .delete(Delete.builder().objects(objectIds).build())
                .overrideConfiguration(CLEANUP.asOverride())
                .build());
        // An error without a key still counts as a failure, so the null stays in the set (an unmodifiable view of a
        // HashSet accepts it); the caller only logs the count.
        Set<String> failedKeys = Collections.unmodifiableSet(
                response.errors().stream().map(S3Error::key).collect(Collectors.toSet()));
        Set<String> errorCodes = response.errors().stream()
                .map(S3Error::code)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        return new DeleteOutcome(failedKeys, errorCodes);
    }
}
