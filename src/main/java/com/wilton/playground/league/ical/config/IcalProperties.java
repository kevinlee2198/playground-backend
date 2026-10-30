package com.wilton.playground.league.ical.config;

import jakarta.validation.constraints.NotEmpty;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Versioned keyring for signing calendar feed URLs: {@code playground.ical.feed-hmac-keys.<version>}. New tokens are
 * signed with {@link #currentVersion()}; every configured version still verifies. Keys are secrets and never appear in
 * exception messages or {@link #toString()}.
 */
@Validated
@ConfigurationProperties(prefix = "playground.ical")
public record IcalProperties(@NotEmpty Map<String, String> feedHmacKeys) {

    static final int MIN_KEY_BYTES = 32;
    private static final Pattern VERSION = Pattern.compile("^v[1-9][0-9]*$");

    public IcalProperties {
        if (feedHmacKeys != null) {
            feedHmacKeys.forEach((version, key) -> {
                if (!VERSION.matcher(version).matches()) {
                    throw new IllegalArgumentException("playground.ical.feed-hmac-keys has invalid version name '"
                            + version + "'; expected v<positive integer>");
                }
                if (key == null || key.getBytes(StandardCharsets.UTF_8).length < MIN_KEY_BYTES) {
                    throw new IllegalArgumentException("playground.ical.feed-hmac-keys." + version
                            + " must be at least " + MIN_KEY_BYTES + " bytes");
                }
            });
            feedHmacKeys = Map.copyOf(feedHmacKeys);
        }
    }

    /** The highest configured version by its numeric part (so {@code v10} beats {@code v9}). */
    public String currentVersion() {
        return feedHmacKeys.keySet().stream()
                .max(Comparator.comparing(IcalProperties::versionNumber))
                .orElseThrow();
    }

    public Optional<byte[]> keyFor(String version) {
        return Optional.ofNullable(feedHmacKeys.get(version)).map(key -> key.getBytes(StandardCharsets.UTF_8));
    }

    private static BigInteger versionNumber(String version) {
        return new BigInteger(version.substring(1));
    }

    @Override
    public String toString() {
        return "IcalProperties[versions=" + feedHmacKeys.keySet() + "]";
    }
}
