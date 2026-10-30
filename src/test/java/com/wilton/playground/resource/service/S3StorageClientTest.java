package com.wilton.playground.resource.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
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
