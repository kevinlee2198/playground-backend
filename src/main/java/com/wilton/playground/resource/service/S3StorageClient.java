package com.wilton.playground.resource.service;

import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Component
public class S3StorageClient {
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

    public String generatePresignedDownloadUrl(String key) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .getObjectRequest(getObjectRequest)
                .signatureDuration(s3Properties.getPresignDuration())
                .build();

        return presigner.presignGetObject(presignRequest).url().toString();
    }

    /**
     * HEADs the object. Returns {@code false} when S3 answers 404 (including {@code NoSuchKeyException});
     * rethrows any other {@link S3Exception}, such as 403, so a misconfiguration is not mistaken for a
     * missing upload.
     */
    public boolean objectExists(String key) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(s3Properties.getBucketName())
                    .key(key)
                    .build());
            return true;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw e;
        }
    }

    public void deleteObject(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(s3Properties.getBucketName())
                .key(key)
                .build());
    }

    public void deleteObjects(List<String> keys) {
        if (keys.isEmpty()) {
            return;
        }
        List<ObjectIdentifier> objectIds = keys.stream()
                .map(k -> ObjectIdentifier.builder().key(k).build())
                .toList();

        s3Client.deleteObjects(DeleteObjectsRequest.builder()
                .bucket(s3Properties.getBucketName())
                .delete(Delete.builder().objects(objectIds).build())
                .build());
    }
}
