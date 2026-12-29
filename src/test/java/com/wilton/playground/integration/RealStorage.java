package com.wilton.playground.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListPartsRequest;
import software.amazon.awssdk.services.s3.model.MultipartUpload;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.CompleteMultipartUploadPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

/**
 * The storage of the end-to-end runs, behind the mocked S3 beans of {@link AbstractIntegrationTest}, for tests about
 * what storage itself accepts and keeps. The mocks reset after each test, so call {@link #answerFor} in
 * {@code @BeforeEach}.
 */
final class RealStorage {

    private static final String BUCKET = "playground-uploads";
    private static final String ACCESS_KEY = "test-access";
    private static final String SECRET_KEY = "test-secret";
    private static final int PORT = 7070;

    @SuppressWarnings("resource")
    private static final GenericContainer<?> gateway = new GenericContainer<>(
                    DockerImageName.parse("versity/versitygw:v1.12.0"))
            .withCreateContainerCmdModifier(command -> command.withEntrypoint(
                    "sh",
                    "-c",
                    "mkdir -p /tmp/gw/%s && exec versitygw --port :%d --access %s --secret %s --health /health posix /tmp/gw"
                            .formatted(BUCKET, PORT, ACCESS_KEY, SECRET_KEY)))
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/health"));

    private static final S3Client client;
    private static final S3Presigner presigner;

    static {
        gateway.start();
        URI endpoint = URI.create("http://" + gateway.getHost() + ":" + gateway.getMappedPort(PORT));
        StaticCredentialsProvider credentials =
                StaticCredentialsProvider.create(AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY));
        client = S3Client.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(credentials)
                .endpointOverride(endpoint)
                .forcePathStyle(true)
                .build();
        presigner = S3Presigner.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(credentials)
                .endpointOverride(endpoint)
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    private RealStorage() {}

    static void answerFor(S3Client mockClient, S3Presigner mockPresigner) {
        doAnswer(call -> client.createMultipartUpload(call.<CreateMultipartUploadRequest>getArgument(0)))
                .when(mockClient)
                .createMultipartUpload(any(CreateMultipartUploadRequest.class));
        doAnswer(call -> client.listPartsPaginator(call.<ListPartsRequest>getArgument(0)))
                .when(mockClient)
                .listPartsPaginator(any(ListPartsRequest.class));
        doAnswer(call -> client.abortMultipartUpload(call.<AbortMultipartUploadRequest>getArgument(0)))
                .when(mockClient)
                .abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        doAnswer(call -> client.headObject(call.<HeadObjectRequest>getArgument(0)))
                .when(mockClient)
                .headObject(any(HeadObjectRequest.class));
        doAnswer(call -> client.getObjectAsBytes(call.<GetObjectRequest>getArgument(0)))
                .when(mockClient)
                .getObjectAsBytes(any(GetObjectRequest.class));
        doAnswer(call -> client.deleteObject(call.<DeleteObjectRequest>getArgument(0)))
                .when(mockClient)
                .deleteObject(any(DeleteObjectRequest.class));
        doAnswer(call -> presigner.presignUploadPart(call.<UploadPartPresignRequest>getArgument(0)))
                .when(mockPresigner)
                .presignUploadPart(any(UploadPartPresignRequest.class));
        doAnswer(call -> presigner.presignCompleteMultipartUpload(
                        call.<CompleteMultipartUploadPresignRequest>getArgument(0)))
                .when(mockPresigner)
                .presignCompleteMultipartUpload(any(CompleteMultipartUploadPresignRequest.class));
        doAnswer(call -> presigner.presignGetObject(call.<GetObjectPresignRequest>getArgument(0)))
                .when(mockPresigner)
                .presignGetObject(any(GetObjectPresignRequest.class));
    }

    static void store(String key, byte[] file) {
        client.putObject(request -> request.bucket(BUCKET).key(key), RequestBody.fromBytes(file));
    }

    static List<String> files() {
        return client.listObjectsV2(request -> request.bucket(BUCKET)).contents().stream()
                .map(S3Object::key)
                .toList();
    }

    static List<String> unfinishedUploads() {
        return client.listMultipartUploads(request -> request.bucket(BUCKET)).uploads().stream()
                .map(MultipartUpload::key)
                .toList();
    }

    static HttpResponse<String> send(String method, String url, byte[] body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try (HttpClient browser = HttpClient.newHttpClient()) {
            return browser.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
