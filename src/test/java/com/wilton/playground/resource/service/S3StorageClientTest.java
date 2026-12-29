package com.wilton.playground.resource.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.StoredObject;
import com.wilton.playground.resource.service.dto.UploadHeader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.AwsRequestOverrideConfiguration;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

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
            properties.getStorage().getVideoUpload().setAddressLifetime(Duration.ofHours(1));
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
        void presignPart_signsTheLengthAndNothingTheBrowserWouldHaveToSet_forAnHour() {
            assertThat(query(realClient.presignPart("game/1/a.mp4", "upload", 2, 7L)))
                    .containsEntry("X-Amz-SignedHeaders", "content-length;host")
                    .containsEntry("partNumber", "2")
                    .containsEntry("uploadId", "upload")
                    .containsEntry("X-Amz-Expires", "3600");
        }

        @Test
        void presignCompletion_signsNoHeaderTheBrowserWouldHaveToSet_forAnHour() {
            assertThat(query(realClient.presignCompletion("game/1/a.mp4", "upload")))
                    .containsEntry("X-Amz-SignedHeaders", "host")
                    .containsEntry("uploadId", "upload")
                    .containsEntry("X-Amz-Expires", "3600");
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

        @Test
        void presignUpload_headersAreSortedByNameBrowserSetOnesDroppedAndMultiValuesJoined() throws Exception {
            PresignedPutObjectRequest presigned = mock(PresignedPutObjectRequest.class);
            Map<String, List<String>> signed = new LinkedHashMap<>();
            signed.put("x-amz-meta-b", List.of("one", "two"));
            signed.put("host", List.of("b.s3.amazonaws.com"));
            signed.put("if-none-match", List.of("*"));
            signed.put("content-length", List.of("2048"));
            signed.put("content-type", List.of("image/png"));
            when(presigned.signedHeaders()).thenReturn(signed);
            when(presigned.url())
                    .thenReturn(URI.create("https://b.s3.amazonaws.com/k").toURL());
            when(presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(presigned);

            PlaygroundConfigurationProperties properties = new PlaygroundConfigurationProperties();
            properties.getStorage().getS3().setBucketName("b");
            properties.getStorage().getS3().setPresignDuration(Duration.ofMinutes(15));

            PresignedUpload upload =
                    new S3StorageClient(s3Client, presigner, properties).presignUpload("k", "image/png", 2048L);

            assertThat(upload.headers())
                    .containsExactly(
                            new UploadHeader("content-type", "image/png"),
                            new UploadHeader("if-none-match", "*"),
                            new UploadHeader("x-amz-meta-b", "one,two"));
        }
    }

    @Nested
    class DownloadUrl {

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
        void downloadUrl_signsResponseContentTypeAndDisposition() {
            String url = realClient.generatePresignedDownloadUrl(
                    "game/1/a.png", "image/png", "inline; filename=\"photo.png\"");

            Map<String, String> params = query(url);
            assertThat(params).containsEntry("response-content-type", "image/png");
            assertThat(params).containsEntry("response-content-disposition", "inline; filename=\"photo.png\"");
            assertThat(params).containsEntry("X-Amz-SignedHeaders", "host");
        }
    }

    @Nested
    class Head {

        @Test
        void head_404_isEmpty() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenThrow(NoSuchKeyException.builder()
                            .statusCode(404)
                            .message("missing")
                            .build());

            assertThat(client.head("k")).isEmpty();
        }

        @Test
        void head_403_rethrows() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenThrow(S3Exception.builder()
                            .statusCode(403)
                            .message("denied")
                            .build());

            assertThatThrownBy(() -> client.head("k")).isInstanceOf(S3Exception.class);
        }

        @Test
        void head_ok_returnsSizeAndEtag() {
            when(s3Client.headObject(any(HeadObjectRequest.class)))
                    .thenReturn(HeadObjectResponse.builder()
                            .contentLength(2048L)
                            .eTag("\"e1\"")
                            .build());

            assertThat(client.head("k")).contains(new StoredObject(2048L, "\"e1\""));
        }
    }

    @Nested
    class ReadPrefix {

        @Test
        void readPrefix_requestsTheRangeBoundToTheEtag() {
            when(s3Client.getObjectAsBytes(any(GetObjectRequest.class)))
                    .thenReturn(ResponseBytes.fromByteArray(
                            GetObjectResponse.builder().build(), new byte[] {1, 2}));

            byte[] bytes = client.readPrefix("k", "\"e1\"", 8192);

            ArgumentCaptor<GetObjectRequest> captor = ArgumentCaptor.forClass(GetObjectRequest.class);
            verify(s3Client).getObjectAsBytes(captor.capture());
            assertThat(captor.getValue().range()).isEqualTo("bytes=0-8191");
            assertThat(captor.getValue().ifMatch()).isEqualTo("\"e1\"");
            assertThat(bytes).containsExactly(1, 2);
        }
    }

    @Nested
    class Moves {

        private static final Path FILE = Path.of("photo");

        @Test
        void download_readsTheVerifiedFile() {
            client.download("incoming/k", "\"e1\"", FILE);

            ArgumentCaptor<GetObjectRequest> captor = ArgumentCaptor.forClass(GetObjectRequest.class);
            verify(s3Client).getObject(captor.capture(), eq(FILE));
            assertThat(captor.getValue().key()).isEqualTo("incoming/k");
            assertThat(captor.getValue().ifMatch()).isEqualTo("\"e1\"");
        }

        @Test
        void store_keepsTheType() {
            client.store("k", "image/png", FILE);

            ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
            verify(s3Client).putObject(captor.capture(), eq(FILE));
            assertThat(captor.getValue().key()).isEqualTo("k");
            assertThat(captor.getValue().contentType()).isEqualTo("image/png");
        }

        @Test
        void copy_copiesTheVerifiedFile() {
            client.copy("incoming/k", "\"e1\"", "k");

            ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
            verify(s3Client).copyObject(captor.capture());
            assertThat(captor.getValue().sourceKey()).isEqualTo("incoming/k");
            assertThat(captor.getValue().copySourceIfMatch()).isEqualTo("\"e1\"");
            assertThat(captor.getValue().destinationKey()).isEqualTo("k");
        }
    }

    @Nested
    class Budgets {

        private void assertBudget(AwsRequestOverrideConfiguration config, Duration attempt, Duration call) {
            assertThat(config.apiCallAttemptTimeout()).contains(attempt);
            assertThat(config.apiCallTimeout()).contains(call);
        }

        @ParameterizedTest
        @ValueSource(strings = {"head", "readPrefix", "deleteRejectedObject"})
        void confirmCalls_carryTheConfirmBudget(String call) {
            AwsRequestOverrideConfiguration config =
                    switch (call) {
                        case "head" -> {
                            when(s3Client.headObject(any(HeadObjectRequest.class)))
                                    .thenReturn(HeadObjectResponse.builder()
                                            .contentLength(1L)
                                            .eTag("\"e1\"")
                                            .build());
                            client.head("k");
                            ArgumentCaptor<HeadObjectRequest> captor = ArgumentCaptor.forClass(HeadObjectRequest.class);
                            verify(s3Client).headObject(captor.capture());
                            yield captor.getValue().overrideConfiguration().orElseThrow();
                        }
                        case "readPrefix" -> {
                            when(s3Client.getObjectAsBytes(any(GetObjectRequest.class)))
                                    .thenReturn(ResponseBytes.fromByteArray(
                                            GetObjectResponse.builder().build(), new byte[0]));
                            client.readPrefix("k", "\"e1\"", 8192);
                            ArgumentCaptor<GetObjectRequest> captor = ArgumentCaptor.forClass(GetObjectRequest.class);
                            verify(s3Client).getObjectAsBytes(captor.capture());
                            yield captor.getValue().overrideConfiguration().orElseThrow();
                        }
                        default -> {
                            client.deleteRejectedObject("k");
                            ArgumentCaptor<DeleteObjectRequest> captor =
                                    ArgumentCaptor.forClass(DeleteObjectRequest.class);
                            verify(s3Client).deleteObject(captor.capture());
                            yield captor.getValue().overrideConfiguration().orElseThrow();
                        }
                    };

            assertBudget(config, Duration.ofSeconds(1), Duration.ofSeconds(2));
        }

        @Test
        void deleteObject_carriesTheAfterCommitBudget() {
            client.deleteObject("k");

            ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
            verify(s3Client).deleteObject(captor.capture());
            assertBudget(
                    captor.getValue().overrideConfiguration().orElseThrow(),
                    Duration.ofSeconds(2),
                    Duration.ofSeconds(5));
        }

        @Test
        void deleteObjects_returnsTheKeysAndCodesS3ReportedAsFailed() {
            when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
                    .thenReturn(DeleteObjectsResponse.builder()
                            .errors(
                                    S3Error.builder()
                                            .key("k2")
                                            .code("AccessDenied")
                                            .build(),
                                    S3Error.builder()
                                            .key("k3")
                                            .code("AccessDenied")
                                            .build(),
                                    S3Error.builder()
                                            .key("k4")
                                            .code("InternalError")
                                            .build())
                            .build());

            DeleteOutcome outcome = client.deleteObjects(List.of("k1", "k2", "k3", "k4"));

            assertThat(outcome.failedKeys()).containsExactlyInAnyOrder("k2", "k3", "k4");
            assertThat(outcome.errorCodes()).containsExactlyInAnyOrder("AccessDenied", "InternalError");
        }

        @Test
        void deleteObjects_errorWithoutKeyOrCode_stillCountsAsAFailure() {
            when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
                    .thenReturn(DeleteObjectsResponse.builder()
                            .errors(
                                    S3Error.builder()
                                            .key("k2")
                                            .code("AccessDenied")
                                            .build(),
                                    S3Error.builder().build())
                            .build());

            DeleteOutcome outcome = client.deleteObjects(List.of("k1", "k2"));

            assertThat(outcome.failedKeys()).hasSize(2).contains("k2");
            assertThat(outcome.errorCodes()).containsExactly("AccessDenied");
        }

        @Test
        void deleteObjects_noErrors_returnsAnEmptyOutcome() {
            when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
                    .thenReturn(DeleteObjectsResponse.builder().build());

            DeleteOutcome outcome = client.deleteObjects(List.of("k1"));

            assertThat(outcome.failedKeys()).isEmpty();
            assertThat(outcome.errorCodes()).isEmpty();
        }

        @Test
        void deleteObjects_noKeys_makesNoCall() {
            DeleteOutcome outcome = client.deleteObjects(List.of());

            verifyNoInteractions(s3Client);
            assertThat(outcome.failedKeys()).isEmpty();
            assertThat(outcome.errorCodes()).isEmpty();
        }

        @Test
        void deleteObjects_carriesTheCleanupBudget() {
            when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
                    .thenReturn(DeleteObjectsResponse.builder().build());

            client.deleteObjects(List.of("a", "b"));

            ArgumentCaptor<DeleteObjectsRequest> captor = ArgumentCaptor.forClass(DeleteObjectsRequest.class);
            verify(s3Client).deleteObjects(captor.capture());
            assertBudget(
                    captor.getValue().overrideConfiguration().orElseThrow(),
                    Duration.ofSeconds(5),
                    Duration.ofSeconds(8));
        }
    }
}
