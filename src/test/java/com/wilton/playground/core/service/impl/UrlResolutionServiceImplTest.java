package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.wilton.playground.common.exception.InputException;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.core.domain.MediaSource;
import java.io.IOException;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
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
        void failedRedirect_isNotAccepted() {
            server.expect(method(HttpMethod.HEAD)).andRespond(withException(new IOException(MARKER)));

            assertThatThrownBy(() -> service.resolve(PASTED_URL)).isInstanceOf(InputNotAcceptedException.class);
        }

        @Test
        void overLongAddress_isRefusedBeforeAnyRequest() {
            assertRefusedBeforeAnyRequest(addressOfLength(2049), SizeException.class);
        }

        @Test
        void addressThatGrowsPastTheLimitWhenNormalized_isRefusedBeforeAnyRequest() {
            assertRefusedBeforeAnyRequest("https://youtube.com/" + "a".repeat(2028), SizeException.class);
        }

        @Test
        void addressAtTheLimit_isAccepted() {
            String url = addressOfLength(2048);
            server.expect(method(HttpMethod.HEAD)).andRespond(withSuccess());
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            assertThat(service.resolve(url).resolvedUrl()).isEqualTo(url);
        }

        @ParameterizedTest
        @ValueSource(strings = {"http://8.8.8.8", "ftp://8.8.8.8", "https://8.8.8.8/a b"})
        void addressThatIsNotHttpsOrIsMalformed_isRefusedBeforeAnyRequest(String url) {
            assertRefusedBeforeAnyRequest(url, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "127.0.0.1",
                    "10.0.0.1",
                    "172.16.0.1",
                    "192.168.1.1",
                    "169.254.1.1",
                    "[::1]",
                    "100.64.0.1",
                    "198.18.0.1",
                    "240.0.0.1",
                    "192.0.2.1",
                    "unknown.invalid"
                })
        void privateOrUnknownHost_isRefusedBeforeAnyRequest(String host) {
            assertRefusedBeforeAnyRequest("https://" + host, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"0.1.2.3", "192.88.99.1", "224.0.0.1"})
        void specialPurposeIpv4Address_isRefusedBeforeAnyRequest(String host) {
            assertRefusedBeforeAnyRequest("https://" + host, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "[fc00::1]",
                    "[fd12:3456:789a::1]",
                    "[fe80::1]",
                    "[fec0::1]",
                    "[ff02::1]",
                    "[::]",
                    "[64:ff9b:1::1]",
                    "[2001:db8::1]",
                    "[3fff::1]"
                })
        void ipv6AddressThatIsNotPublic_isRefusedBeforeAnyRequest(String host) {
            assertRefusedBeforeAnyRequest("https://" + host, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "[::ffff:a00:1]",
                    "[::ffff:7f00:1]",
                    "[::ffff:a9fe:101]",
                    "[::a00:1]",
                    "[::7f00:1]",
                    "[::a9fe:101]",
                    "[::808:808]",
                    "[2002:a00:1::1]",
                    "[2002:7f00:1::1]",
                    "[2002:a9fe:101::1]",
                    "[2002:808:808::1]",
                    "[64:ff9b::a00:1]",
                    "[64:ff9b::7f00:1]",
                    "[64:ff9b::a9fe:101]",
                    "[64:ff9b::808:808]",
                    "[2001:0:808:808::f5ff:fffe]",
                    "[2001:0:808:808::80ff:fffe]",
                    "[2001:0:808:808::5601:fefe]",
                    "[2001:0:808:808::f7f7:f7f7]"
                })
        void ipv6AddressThatCarriesAnIpv4Address_isRefusedBeforeAnyRequest(String host) {
            assertRefusedBeforeAnyRequest("https://" + host, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "1.1.1.1",
                    "100.63.0.1",
                    "100.128.0.1",
                    "172.32.0.1",
                    "[::ffff:808:808]",
                    "[2001:4860:4860::8888]",
                    "[2606:4700:4700::1111]",
                    "[2a00:1450:4001::1]"
                })
        void publicAddress_isAccepted(String host) {
            String url = "https://" + host;
            server.expect(method(HttpMethod.HEAD)).andRespond(withSuccess());
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            assertThat(service.resolve(url).resolvedUrl()).isEqualTo(url);
        }

        @Test
        void redirectToAnInternalAddress_isRefusedWhenTheClientConnects() {
            RestClient.Builder redirecting = RestClient.builder().requestInterceptor((request, body, execution) -> {
                if (request.getMethod() != HttpMethod.HEAD) {
                    return execution.execute(request, body);
                }
                var redirect = new MockClientHttpResponse(new byte[0], HttpStatus.FOUND);
                redirect.getHeaders().setLocation(URI.create("https://127.0.0.1"));
                return redirect;
            });
            service = new UrlResolutionServiceImpl(redirecting, "");

            assertThatThrownBy(() -> service.resolve(PASTED_URL)).isInstanceOf(InputNotAcceptedException.class);
        }

        @Test
        void redirectToHttp_isNotAccepted() {
            expectRedirectTo("http://8.8.8.8");

            assertThatThrownBy(() -> service.resolve(PASTED_URL)).isInstanceOf(InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"https://8.8.8.8:80", "https://8.8.8.8:8443/a", "https://www.youtube.com:8443/a"})
        void addressOnAnotherPort_isRefusedBeforeAnyRequest(String url) {
            assertRefusedBeforeAnyRequest(url, InputNotAcceptedException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"https://1.1.1.1:8443/a", "https://host_name.test:8443/a"})
        void redirectToAnotherPort_isRefusedBeforeItIsRequested(String url) {
            server.expect(requestTo(PASTED_URL)).andRespond(redirectTo(url));

            assertThatThrownBy(() -> service.resolve(PASTED_URL)).isInstanceOf(InputNotAcceptedException.class);

            server.verify();
        }

        @Test
        void addressThatNamesTheStandardPort_isFollowed() {
            server.expect(method(HttpMethod.HEAD))
                    .andExpect(requestTo(PASTED_URL))
                    .andRespond(withSuccess());
            server.expect(method(HttpMethod.GET)).andRespond(withResourceNotFound());

            assertThat(service.resolve("https://8.8.8.8:443/" + MARKER).resolvedUrl())
                    .isEqualTo(PASTED_URL);

            server.verify();
        }

        @ParameterizedTest
        @ValueSource(strings = {"https://1.1.1.1/a", "https://1.1.1.1:443/a"})
        void redirectOnTheStandardPort_isFollowed(String url) {
            server.expect(requestTo(PASTED_URL)).andRespond(redirectTo(url));
            server.expect(method(HttpMethod.HEAD)).andExpect(requestTo(url)).andRespond(withSuccess());
            server.expect(method(HttpMethod.GET)).andExpect(requestTo(url)).andRespond(withResourceNotFound());

            assertThat(service.resolve(PASTED_URL).resolvedUrl()).isEqualTo(url);

            server.verify();
        }

        @Test
        void linkToAKnownVideoSite_getsItsTitle() {
            expectRedirectTo(YOUTUBE_URL);
            server.expect(method(HttpMethod.GET))
                    .andRespond(withSuccess("{\"title\": \"Final\"}", MediaType.APPLICATION_JSON));

            assertThat(service.resolve(PASTED_URL).title()).isEqualTo("Final");
        }

        @Test
        void redirectToAnOverLongAddress_isNotAccepted() {
            expectRedirectTo(addressOfLength(2049));

            assertThatThrownBy(() -> service.resolve(PASTED_URL)).isInstanceOf(InputNotAcceptedException.class);
        }

        private void assertRefusedBeforeAnyRequest(String url, Class<? extends InputException> refusal) {
            server.expect(never(), anything());

            assertThatThrownBy(() -> service.resolve(url)).isInstanceOf(refusal);

            server.verify();
        }

        private String addressOfLength(int length) {
            String start = "https://8.8.8.8/";
            return start + "a".repeat(length - start.length());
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
