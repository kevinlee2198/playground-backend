package com.wilton.playground.league.ical.config;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code playground.api-base-url}: the public origin of this API, used to build absolute calendar feed URLs. Never
 * derived from request headers. Binds only that one property so it coexists with
 * {@code PlaygroundConfigurationProperties} on the same prefix.
 */
@Validated
@ConfigurationProperties(prefix = "playground")
public record ApiBaseUrlProperties(@NotNull URI apiBaseUrl) {

    private static final Set<String> PLAIN_HTTP_HOSTS = Set.of("localhost", "127.0.0.1");

    public ApiBaseUrlProperties {
        if (apiBaseUrl != null) {
            if (!apiBaseUrl.isAbsolute() || apiBaseUrl.getHost() == null) {
                throw new IllegalArgumentException("playground.api-base-url must be an absolute URL");
            }
            if (apiBaseUrl.getRawUserInfo() != null) {
                throw new IllegalArgumentException("playground.api-base-url must not contain user info");
            }
            boolean https = "https".equalsIgnoreCase(apiBaseUrl.getScheme());
            boolean localHttp =
                    "http".equalsIgnoreCase(apiBaseUrl.getScheme()) && PLAIN_HTTP_HOSTS.contains(apiBaseUrl.getHost());
            if (!https && !localHttp) {
                throw new IllegalArgumentException(
                        "playground.api-base-url must use https (http is allowed only for localhost)");
            }
            if (apiBaseUrl.getRawQuery() != null || apiBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("playground.api-base-url must not have a query or fragment");
            }
            String value = apiBaseUrl.toString();
            int end = value.length();
            while (end > 0 && value.charAt(end - 1) == '/') {
                end--;
            }
            apiBaseUrl = URI.create(value.substring(0, end));
        }
    }
}
