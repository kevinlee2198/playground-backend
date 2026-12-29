package com.wilton.playground.resource.service;

import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.StoredObject;
import com.wilton.playground.resource.service.dto.StoredPart;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.nio.file.Path;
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
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListPartsRequest;
import software.amazon.awssdk.services.s3.model.NoSuchUploadException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.CompleteMultipartUploadPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

@Component
public class S3StorageClient {
    record Budget(Duration attempt, Duration call) {
        Consumer<AwsRequestOverrideConfiguration.Builder> asOverride() {
            return o -> o.apiCallAttemptTimeout(attempt).apiCallTimeout(call);
        }
    }

    static final Budget CONFIRM = new Budget(Duration.ofSeconds(1), Duration.ofSeconds(2));
    static final Budget PHOTO = new Budget(Duration.ofSeconds(8), Duration.ofSeconds(8));
    static final Budget COPY = new Budget(Duration.ofSeconds(15), Duration.ofSeconds(15));
    static final Budget AFTER_COMMIT = new Budget(Duration.ofSeconds(2), Duration.ofSeconds(5));
    static final Budget CLEANUP = new Budget(Duration.ofSeconds(5), Duration.ofSeconds(8));

    /** S3 refuses a {@link #deleteObjects} call with more keys. */
    public static final int MAX_KEYS_PER_DELETE = 1_000;

    private static final Set<String> BROWSER_SET_HEADERS = Set.of("host", "content-length");

    private final S3Client s3Client;
    private final S3Presigner presigner;
    private final ResourceStorageProperties.S3 s3Properties;
    private final ResourceStorageProperties.VideoUpload videoUploadProperties;

    @Autowired
    public S3StorageClient(
            S3Client s3Client, S3Presigner presigner, PlaygroundConfigurationProperties configProperties) {
        this.s3Client = s3Client;
        this.presigner = presigner;
        this.s3Properties = configProperties.getStorage().getS3();
        this.videoUploadProperties = configProperties.getStorage().getVideoUpload();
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

    /** Opens an upload that storage puts together from parts. Returns the id storage knows it by. */
    public String startUploadInParts(String key, String mimeType) {
        return s3Client.createMultipartUpload(CreateMultipartUploadRequest.builder()
                        .bucket(s3Properties.getBucketName())
                        .key(key)
                        .contentType(mimeType)
                        .overrideConfiguration(CONFIRM.asOverride())
                        .build())
                .uploadId();
    }

    /**
     * Presigns the PUT of one part. The signature covers its {@code Content-Length}, so S3 refuses a part of any other
     * size.
     */
    public String presignPart(String key, String uploadId, int partNumber, long contentLength) {
        UploadPartRequest part = UploadPartRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .uploadId(uploadId)
                .partNumber(partNumber)
                .contentLength(contentLength)
                .build();
        return presigner
                .presignUploadPart(UploadPartPresignRequest.builder()
                        .uploadPartRequest(part)
                        .signatureDuration(videoUploadProperties.getAddressLifetime())
                        .build())
                .url()
                .toString();
    }

    /** Presigns the POST that puts the parts together. The list of parts is its body and is not signed. */
    public String presignCompletion(String key, String uploadId) {
        CompleteMultipartUploadRequest completion = CompleteMultipartUploadRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .uploadId(uploadId)
                .build();
        return presigner
                .presignCompleteMultipartUpload(CompleteMultipartUploadPresignRequest.builder()
                        .completeMultipartUploadRequest(completion)
                        .signatureDuration(videoUploadProperties.getAddressLifetime())
                        .build())
                .url()
                .toString();
    }

    /** The parts that arrived, by number. Empty when storage does not know the upload, or it was completed. */
    public Optional<List<StoredPart>> findStoredParts(String key, String uploadId) {
        ListPartsRequest request = ListPartsRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .uploadId(uploadId)
                .overrideConfiguration(CONFIRM.asOverride())
                .build();
        try {
            return Optional.of(s3Client.listPartsPaginator(request).parts().stream()
                    .map(part -> new StoredPart(part.partNumber(), part.size(), part.eTag()))
                    .toList());
        } catch (NoSuchUploadException _) {
            return Optional.empty();
        }
    }

    /** Succeeds as well when the upload was aborted or completed before. */
    public void abortUploadInParts(String key, String uploadId) {
        try {
            s3Client.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(s3Properties.getBucketName())
                    .key(key)
                    .uploadId(uploadId)
                    .overrideConfiguration(AFTER_COMMIT.asOverride())
                    .build());
        } catch (NoSuchUploadException _) {
        }
    }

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

    /** {@code target} must not exist yet. */
    public void download(String key, String eTag, Path target) {
        s3Client.getObject(
                GetObjectRequest.builder()
                        .bucket(s3Properties.getBucketName())
                        .key(key)
                        .ifMatch(eTag)
                        .overrideConfiguration(PHOTO.asOverride())
                        .build(),
                target);
    }

    public void store(String key, String mimeType, Path file) {
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(s3Properties.getBucketName())
                        .key(key)
                        .contentType(mimeType)
                        .overrideConfiguration(PHOTO.asOverride())
                        .build(),
                file);
    }

    public void copy(String key, String eTag, String targetKey) {
        s3Client.copyObject(CopyObjectRequest.builder()
                .sourceBucket(s3Properties.getBucketName())
                .sourceKey(key)
                .copySourceIfMatch(eTag)
                .destinationBucket(s3Properties.getBucketName())
                .destinationKey(targetKey)
                .overrideConfiguration(COPY.asOverride())
                .build());
    }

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
