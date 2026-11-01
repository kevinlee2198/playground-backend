package com.wilton.playground.league.ical.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class IcalPropertiesTest {

    private static final String KEY_32 = "0123456789abcdef0123456789abcdef";
    private static final String BASE_URL = "playground.api-base-url=https://api.playground.test/";
    private static final String V1 = "playground.ical.feed-hmac-keys.v1=" + KEY_32;

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(IcalFeedConfiguration.class);

    @Test
    void validProperties_bind() {
        runner.withPropertyValues(BASE_URL, V1).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ApiBaseUrlProperties.class).apiBaseUrl())
                    .isEqualTo(URI.create("https://api.playground.test"));
            IcalProperties ical = context.getBean(IcalProperties.class);
            assertThat(ical.currentVersion()).isEqualTo("v1");
            assertThat(ical.keyFor("v1")).hasValue(KEY_32.getBytes());
            assertThat(ical.keyFor("v2")).isEmpty();
        });
    }

    @Test
    void twoVersions_currentIsHighest() {
        runner.withPropertyValues(BASE_URL, V1, "playground.ical.feed-hmac-keys.v2=" + KEY_32.toUpperCase())
                .run(context -> {
                    IcalProperties ical = context.getBean(IcalProperties.class);
                    assertThat(ical.currentVersion()).isEqualTo("v2");
                    assertThat(ical.keyFor("v1")).isPresent();
                    assertThat(ical.keyFor("v2")).isPresent();
                });
        runner.withPropertyValues(
                        BASE_URL,
                        "playground.ical.feed-hmac-keys.v9=" + KEY_32,
                        "playground.ical.feed-hmac-keys.v10=" + KEY_32)
                .run(context -> assertThat(context.getBean(IcalProperties.class).currentVersion())
                        .isEqualTo("v10"));
    }

    @Test
    void missingKeyring_failsStartup() {
        assertFailsWith(runner.withPropertyValues(BASE_URL), "feedHmacKeys", "apiBaseUrl", "api-base-url");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "v0", "vx"})
    void badVersionName_failsStartup(String version) {
        assertFailsWith(
                runner.withPropertyValues(BASE_URL, "playground.ical.feed-hmac-keys." + version + "=" + KEY_32),
                "playground.ical.feed-hmac-keys has invalid version name '" + version + "'");
    }

    @Test
    void shortKey_failsStartup() {
        assertFailsWith(
                runner.withPropertyValues(BASE_URL, "playground.ical.feed-hmac-keys.v1=" + KEY_32.substring(1)),
                "playground.ical.feed-hmac-keys.v1 must be at least 32 bytes");
    }

    @Test
    void multiByteKey_isMeasuredInUtf8Bytes() {
        String bytes32 = "é".repeat(16);
        runner.withPropertyValues(BASE_URL, "playground.ical.feed-hmac-keys.v1=" + bytes32)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(IcalProperties.class).keyFor("v1"))
                            .hasValue(bytes32.getBytes(StandardCharsets.UTF_8));
                });
        assertFailsWith(
                runner.withPropertyValues(BASE_URL, "playground.ical.feed-hmac-keys.v1=" + "é".repeat(15) + "a"),
                "playground.ical.feed-hmac-keys.v1 must be at least 32 bytes");
    }

    @Test
    void failureMessage_doesNotContainKey() {
        String shortKey = "short-secret-key-value";
        runner.withPropertyValues(BASE_URL, "playground.ical.feed-hmac-keys.v1=" + shortKey)
                .run(context -> {
                    assertThat(context).hasFailed();
                    Throwable failure = context.getStartupFailure();
                    for (Throwable t = failure; t != null; t = t.getCause()) {
                        assertThat(String.valueOf(t.getMessage())).doesNotContain(shortKey);
                    }
                    assertThat(rootMessage(failure)).contains("playground.ical.feed-hmac-keys.v1");
                });
    }

    @Test
    void toString_doesNotContainKey() {
        assertThat(new IcalProperties(Map.of("v1", KEY_32)).toString()).doesNotContain(KEY_32);
    }

    @Test
    void missingApiBaseUrl_failsStartup() {
        assertFailsWith(runner.withPropertyValues(V1), "apiBaseUrl", "feedHmacKeys", "feed-hmac-keys");
    }

    @Test
    void httpNonLocalhost_failsStartup() {
        assertFailsWith(
                runner.withPropertyValues("playground.api-base-url=http://api.playground.test", V1),
                "playground.api-base-url must use https");
    }

    @Test
    void httpLocalhost_binds() {
        runner.withPropertyValues("playground.api-base-url=http://localhost:8080", V1)
                .run(context -> assertThat(
                                context.getBean(ApiBaseUrlProperties.class).apiBaseUrl())
                        .isEqualTo(URI.create("http://localhost:8080")));
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.playground.test?a=b, must not have a query or fragment",
        "https://api.playground.test#f, must not have a query or fragment",
        "/api, must be an absolute URL",
        "https://user:pass@api.playground.test, must not contain user info",
    })
    void invalidBaseUrl_failsStartup(String url, String reason) {
        assertFailsWith(
                runner.withPropertyValues("playground.api-base-url=" + url, V1), "playground.api-base-url " + reason);
    }

    @Test
    void userinfo_isNotEchoedInFailure() {
        runner.withPropertyValues("playground.api-base-url=https://user:pass@api.playground.test", V1)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(rootMessage(context.getStartupFailure())).doesNotContain("user:pass");
                });
    }

    @Test
    void allTrailingSlashesStripped() {
        runner.withPropertyValues("playground.api-base-url=https://api.playground.test///", V1)
                .run(context -> assertThat(
                                context.getBean(ApiBaseUrlProperties.class).apiBaseUrl())
                        .isEqualTo(URI.create("https://api.playground.test")));
    }

    @Test
    void envVarKeyring_binds() {
        runner.withInitializer(context -> {
                    StandardEnvironment environment = (StandardEnvironment) context.getEnvironment();
                    environment
                            .getPropertySources()
                            // Boot applies env-var name mapping only to a source named "systemEnvironment".
                            .replace(
                                    StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                    new SystemEnvironmentPropertySource(
                                            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                            Map.of("PLAYGROUND_ICAL_FEEDHMACKEYS_V1", KEY_32)));
                    environment
                            .getPropertySources()
                            .addLast(new MapPropertySource(
                                    "testBase", Map.of("playground.api-base-url", "https://api.playground.test")));
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    IcalProperties ical = context.getBean(IcalProperties.class);
                    assertThat(ical.currentVersion()).isEqualTo("v1");
                    assertThat(ical.keyFor("v1")).isPresent();
                });
    }

    /** Asserts startup failed with a cause chain containing {@code expected} and none of {@code absent}. */
    private static void assertFailsWith(ApplicationContextRunner configured, String expected, String... absent) {
        configured.run(context -> {
            assertThat(context).hasFailed();
            String chain = rootMessage(context.getStartupFailure());
            assertThat(chain).contains(expected);
            for (String other : absent) {
                assertThat(chain).doesNotContain(other);
            }
        });
    }

    private static String rootMessage(Throwable failure) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            all.append(t.getMessage()).append('\n');
        }
        return all.toString();
    }
}
