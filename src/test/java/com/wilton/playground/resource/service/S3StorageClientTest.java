package com.wilton.playground.resource.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class S3StorageClientTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private S3Presigner presigner;

    private S3StorageClient client;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        PlaygroundConfigurationProperties configProperties = new PlaygroundConfigurationProperties();
        configProperties.getStorage().getS3().setBucketName("b");
        client = new S3StorageClient(s3Client, presigner, configProperties);
    }

    @Nested
    class PresignUpload {

        private static final Set<String> SIGV4_PARAMETERS = Set.of(
                "X-Amz-Algorithm",
                "X-Amz-Credential",
                "X-Amz-Date",
                "X-Amz-Expires",
                "X-Amz-SignedHeaders",
                "X-Amz-Signature");

        private S3Presigner realPresigner;
        private S3StorageClient realClient;

        @BeforeEach
        void setUpRealPresigner() {
            realPresigner = S3Presigner.builder()
                    .region(Region.US_EAST_1)
                    .credentialsProvider(
                            StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIAEXAMPLE", "secret")))
                    .build();
            PlaygroundConfigurationProperties properties = new PlaygroundConfigurationProperties();
            properties.getStorage().getS3().setBucketName("b");
            properties.getStorage().getS3().setPresignDuration(Duration.ofMinutes(15));
            realClient = new S3StorageClient(s3Client, realPresigner, properties);
        }

        @AfterEach
        void closePresigner() {
            realPresigner.close();
        }

        private Map<String, String> query(String url) {
            Map<String, String> params = new TreeMap<>();
            for (String pair : URI.create(url).getRawQuery().split("&")) {
                String[] parts = pair.split("=", 2);
                params.put(
                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
            return params;
        }

        @Test
        void presignUpload_signsExactlyContentLengthContentTypeHostAndIfNoneMatch() {
            PresignedUpload upload = realClient.presignUpload("game/1/a.png", "image/png", 2048L);

            assertThat(query(upload.url()))
                    .containsEntry("X-Amz-SignedHeaders", "content-length;content-type;host;if-none-match");
        }

        @Test
        void presignUpload_queryCarriesOnlyTheSigV4Parameters() {
            PresignedUpload upload = realClient.presignUpload("game/1/a.png", "image/png", 2048L);

            assertThat(query(upload.url()).keySet()).containsExactlyInAnyOrderElementsOf(SIGV4_PARAMETERS);
        }

        @Test
        void presignUpload_headersAreContentTypeAndIfNoneMatchOnly() {
            PresignedUpload upload = realClient.presignUpload("game/1/a.png", "image/png", 2048L);

            assertThat(upload.headers())
                    .containsExactly(
                            new UploadHeader("content-type", "image/png"), new UploadHeader("if-none-match", "*"));
        }
    }

    @Nested
    class ObjectExists {

        @Test
        void objectExists_404_returnsFalse() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenThrow(NoSuchKeyException.builder()
                            .statusCode(404)
                            .message("missing")
                            .build());

            assertThat(client.objectExists("k")).isFalse();
        }

        @Test
        void objectExists_403_rethrows() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenThrow(S3Exception.builder()
                            .statusCode(403)
                            .message("denied")
                            .build());

            assertThatThrownBy(() -> client.objectExists("k")).isInstanceOf(S3Exception.class);
        }

        @Test
        void objectExists_ok_returnsTrue() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenReturn(HeadObjectResponse.builder().build());

            assertThat(client.objectExists("k")).isTrue();
        }
    }
}
