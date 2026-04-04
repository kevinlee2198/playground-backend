package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.UrlResolutionErrorCode;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockitoAnnotations;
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
            // Should not throw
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
            // Should not throw
            service.validateUrlLength(exactUrl);
        }
    }
}
