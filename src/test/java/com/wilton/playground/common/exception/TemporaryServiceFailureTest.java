package com.wilton.playground.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

import com.sun.net.httpserver.HttpServer;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.S3StorageClient;
import dev.cerbos.sdk.CerbosClientBuilder;
import dev.cerbos.sdk.CerbosException;
import dev.cerbos.sdk.builders.Principal;
import dev.cerbos.sdk.builders.Resource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class TemporaryServiceFailureTest {

    @Test
    void anAuthorisationServiceThatIsNotThere_isTemporary() throws Exception {
        assertThat(failureOfACheckAgainst(closedPort()))
                .isInstanceOf(CerbosException.class)
                .matches(TemporaryFailures::isTemporary);
    }

    @Test
    void anAuthorisationServiceThatNeverAnswers_isTemporary() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            assertThat(failureOfACheckAgainst(silent.getLocalPort()))
                    .isInstanceOf(CerbosException.class)
                    .matches(TemporaryFailures::isTemporary);
        }
    }

    @ParameterizedTest
    @CsvSource({"503, true", "500, true", "429, true", "403, false"})
    void storageThatAnswersWithAnError_isTemporaryByItsStatus(int status, boolean temporary) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        try {
            assertThat(TemporaryFailures.isTemporary(
                            failureOfAReadFrom(server.getAddress().getPort())))
                    .isEqualTo(temporary);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void storageThatAnswersTooLate_isTemporary() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Thread::startVirtualThread);
        server.createContext("/", exchange -> {
            try {
                done.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        try {
            assertThat(failureOfAReadFrom(server.getAddress().getPort())).matches(TemporaryFailures::isTemporary);
        } finally {
            done.countDown();
            server.stop(0);
        }
    }

    @Test
    void storageThatIsNotThere_isTemporary() throws Exception {
        assertThat(failureOfAReadFrom(closedPort())).matches(TemporaryFailures::isTemporary);
    }

    private static Throwable failureOfACheckAgainst(int port) throws Exception {
        var client =
                new CerbosClientBuilder("localhost:" + port).withPlaintext().buildBlockingClient();
        return catchThrowable(
                () -> client.check(Principal.newInstance("1", "user"), Resource.newInstance("game", "1"), "read"));
    }

    private static Throwable failureOfAReadFrom(int port) {
        PlaygroundConfigurationProperties properties = new PlaygroundConfigurationProperties();
        properties.getStorage().getS3().setBucketName("bucket");
        try (S3Client client = S3Client.builder()
                .endpointOverride(URI.create("http://localhost:" + port))
                .forcePathStyle(true)
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("id", "secret")))
                .build()) {
            S3StorageClient storage = new S3StorageClient(client, mock(S3Presigner.class), properties);
            return catchThrowable(() -> storage.head("key"));
        }
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
