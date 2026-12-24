package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.UrlResolutionErrorCode;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class UrlResolutionServiceImplTest {

    private UrlResolutionServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new UrlResolutionServiceImpl(RestClient.builder(), "");
    }

    @Nested
    class SchemeValidation {

        @Test
        void rejects_httpUrls() {
            assertThatThrownBy(() -> service.validateScheme("http://example.com"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.INVALID_SCHEME));
        }

        @Test
        void rejects_ftpUrls() {
            assertThatThrownBy(() -> service.validateScheme("ftp://example.com"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.INVALID_SCHEME));
        }

        @Test
        void accepts_httpsUrls() {
            service.validateScheme("https://example.com");
        }
    }

    @Nested
    class SsrfPrevention {

        @Test
        void rejects_loopbackAddress() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("127.0.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_privateClassA() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("10.0.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_privateClassC() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("192.168.1.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_privateClassB() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("172.16.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_linkLocalAddress() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("169.254.1.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_ipv6Loopback() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("::1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_carrierGradeNat() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("100.64.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_benchmarkRange() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("198.18.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_reservedRange() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("240.0.0.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }

        @Test
        void rejects_testNet1() {
            assertThatThrownBy(() -> service.resolveAndValidateIp("192.0.2.1"))
                    .isInstanceOf(UrlResolutionException.class)
                    .satisfies(ex -> assertThat(((UrlResolutionException) ex).getErrorCode())
                            .isEqualTo(UrlResolutionErrorCode.SSRF_BLOCKED));
        }
    }

    @Nested
    class ProviderDetection {

        @Test
        void detects_youtubeByDomain() {
            assertThat(service.detectProvider("www.youtube.com")).isEqualTo(MediaSource.YOUTUBE);
        }

        @Test
        void detects_youtubeByShortDomain() {
            assertThat(service.detectProvider("youtu.be")).isEqualTo(MediaSource.YOUTUBE);
        }

        @Test
        void detects_twitchByDomain() {
            assertThat(service.detectProvider("twitch.tv")).isEqualTo(MediaSource.TWITCH);
        }

        @Test
        void detects_hudlByDomain() {
            assertThat(service.detectProvider("hudl.com")).isEqualTo(MediaSource.HUDL);
        }

        @Test
        void detects_vimeoByDomain() {
            assertThat(service.detectProvider("vimeo.com")).isEqualTo(MediaSource.VIMEO);
        }

        @Test
        void detects_tiktokByDomain() {
            assertThat(service.detectProvider("tiktok.com")).isEqualTo(MediaSource.TIKTOK);
        }

        @Test
        void detects_instagramByDomain() {
            assertThat(service.detectProvider("instagram.com")).isEqualTo(MediaSource.INSTAGRAM);
        }

        @Test
        void detects_customUrlForUnknownDomain() {
            assertThat(service.detectProvider("example.com")).isEqualTo(MediaSource.CUSTOM_URL);
        }
    }

    @Nested
    class UrlNormalization {

        @Test
        void strips_urlFragments() {
            String result = service.normalizeUrl("https://example.com/page#section");
            assertThat(result).isEqualTo("https://example.com/page");
        }

        @Test
        void sorts_queryParametersAlphabetically() {
            String result = service.normalizeUrl("https://example.com/page?z=1&a=2&m=3");
            assertThat(result).isEqualTo("https://example.com/page?a=2&m=3&z=1");
        }

        @Test
        void strips_trackingParameters() {
            String result = service.normalizeUrl(
                    "https://example.com/page?utm_source=test&utm_medium=cpc&real=value&fbclid=abc&gclid=def");
            assertThat(result).isEqualTo("https://example.com/page?real=value");
        }

        @Test
        void normalizes_wwwPrefix_forYouTube() {
            String result = service.normalizeUrl("https://youtube.com/watch?v=dQw4w9WgXcQ");
            assertThat(result).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        }

        @Test
        void normalizes_youtubeShortUrl() {
            String result = service.normalizeUrl("https://youtu.be/dQw4w9WgXcQ");
            assertThat(result).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        }
    }

    @Nested
    class UrlLengthValidation {

        @Test
        void rejects_urlsLongerThan2048Characters() {
            String longUrl = "https://example.com/" + "a".repeat(2040);
            assertThatThrownBy(() -> service.validateUrlLength(longUrl)).isInstanceOf(UrlResolutionException.class);
        }

        @Test
        void accepts_urlsAtExactly2048Characters() {
            String exactUrl = "https://ex.com/" + "a".repeat(2033);
            assertThat(exactUrl.length()).isEqualTo(2048);
            service.validateUrlLength(exactUrl);
        }
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class PastedUrlStaysPrivate {

        private static final String MARKER = "leaked-marker";
        private static final String PASTED_URL = "https://8.8.8.8/" + MARKER;
        private static final String YOUTUBE_URL = "https://www.youtube.com/" + MARKER;
        private static final String INSTAGRAM_URL = "https://www.instagram.com/" + MARKER;

        private MockRestServiceServer server;

        @BeforeEach
        void setUp() {
            RestClient.Builder mockedClient = RestClient.builder();
            server = MockRestServiceServer.bindTo(mockedClient).build();
            RestClient.Builder builder = mock(RestClient.Builder.class, RETURNS_SELF);
            when(builder.build()).thenReturn(mockedClient.build());
            service = new UrlResolutionServiceImpl(builder, "made-up-app-token");
        }

        @Test
        void tooManyRedirects_logsTheLimitOnly(CapturedOutput output) {
            server.expect(times(3), method(HttpMethod.HEAD)).andRespond(redirectTo("https://example.test/" + MARKER));
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            service.resolve(PASTED_URL);

            assertThat(output.getAll())
                    .contains("Redirect chain exceeded 3 hops")
                    .doesNotContain(MARKER, "example.test", "8.8.8.8");
        }

        @Test
        void emptyOEmbedAnswer_logsTheSourceOnly(CapturedOutput output) {
            expectRedirectTo(YOUTUBE_URL);
            server.expect(method(HttpMethod.GET)).andRespond(withNoContent());
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            service.resolve(PASTED_URL);

            assertThat(output.getAll())
                    .contains("oEmbed returned null (source: YOUTUBE)")
                    .doesNotContain(MARKER, "youtube.com");
        }

        @Test
        void failedOEmbed_logsTheSourceAndTheClassOnly(CapturedOutput output) {
            expectRedirectTo(YOUTUBE_URL);
            server.expect(method(HttpMethod.GET)).andRespond(withException(new IOException(MARKER)));
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            service.resolve(PASTED_URL);

            assertThat(output.getAll())
                    .contains("oEmbed fetch failed (source: YOUTUBE): ResourceAccessException")
                    .doesNotContain(MARKER, "youtube.com");
        }

        @Test
        void failedInstagramOEmbed_logsTheClassOnly(CapturedOutput output) {
            expectRedirectTo(INSTAGRAM_URL);
            server.expect(method(HttpMethod.GET)).andRespond(withException(new IOException(MARKER)));
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            service.resolve(PASTED_URL);

            assertThat(output.getAll())
                    .contains("Instagram oEmbed fetch failed: ResourceAccessException")
                    .doesNotContain(MARKER, "instagram.com", "graph.facebook.com");
        }

        @Test
        void failedOpenGraph_logsTheClassOnly(CapturedOutput output) {
            server.expect(method(HttpMethod.HEAD)).andRespond(withSuccess());
            server.expect(method(HttpMethod.GET)).andRespond(withException(new IOException(MARKER)));

            service.resolve(PASTED_URL);

            assertThat(output.getAll())
                    .contains("OpenGraph extraction failed: ResourceAccessException")
                    .doesNotContain(MARKER, "8.8.8.8");
        }

        @Test
        void failedRedirect_throwsAFixedMessage() {
            server.expect(method(HttpMethod.HEAD)).andRespond(withException(new IOException(MARKER)));

            assertThatThrownBy(() -> service.resolve(PASTED_URL))
                    .isInstanceOf(UrlResolutionException.class)
                    .hasMessage("Failed to follow redirect");
        }

        @Test
        void timedOutRequest_throwsAFixedMessage() {
            server.expect(method(HttpMethod.HEAD)).andRespond(withException(new SocketTimeoutException(MARKER)));

            assertThatThrownBy(() -> service.resolve(PASTED_URL))
                    .isInstanceOf(UrlResolutionException.class)
                    .hasMessage("Request timed out");
        }

        @Test
        void malformedUrl_throwsAFixedMessage() {
            assertThatThrownBy(() -> service.validateScheme("https://example.test/" + MARKER + " a"))
                    .isInstanceOf(UrlResolutionException.class)
                    .hasMessage("Invalid URL format");
        }

        @Test
        void unknownHost_throwsAFixedMessage() {
            assertThatThrownBy(() -> service.resolveAndValidateIp(MARKER + ".invalid"))
                    .isInstanceOf(UrlResolutionException.class)
                    .hasMessage("DNS resolution failed");
        }

        private void expectRedirectTo(String url) {
            server.expect(method(HttpMethod.HEAD)).andRespond(redirectTo(url));
            server.expect(method(HttpMethod.HEAD)).andRespond(withSuccess());
        }

        private ResponseCreator redirectTo(String url) {
            return withStatus(HttpStatus.FOUND).location(URI.create(url));
        }
    }
}
