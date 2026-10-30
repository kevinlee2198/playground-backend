package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.config.IcalProperties;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Issues and verifies feed-scoped calendar tokens: {@code v<n>.<userId>.<MAC>} where the MAC is
 * {@code HMAC-SHA256(key[v<n>], userId|kind|ownerId|icalToken)}, base64url without padding. The key is chosen by the
 * token's own version prefix, so keys can be rotated by adding a version. Neither keys, tokens nor MACs appear in
 * exception messages.
 */
@Component
public class IcalFeedTokenCodec {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int PARTS = 3;

    private final IcalProperties properties;

    @Autowired
    public IcalFeedTokenCodec(IcalProperties properties) {
        this.properties = properties;
    }

    public String issue(Long userId, OwnerType kind, Long ownerId, String icalToken) {
        String version = properties.currentVersion();
        byte[] key = properties.keyFor(version).orElseThrow();
        return version + "." + userId + "." + mac(key, userId, kind, ownerId, icalToken);
    }

    public Optional<Long> userIdOf(String token) {
        return parse(token).map(Parsed::userId);
    }

    public boolean verify(String token, Long userId, OwnerType kind, Long ownerId, String icalToken) {
        Optional<Parsed> parsed = parse(token);
        if (parsed.isEmpty() || !parsed.get().userId().equals(userId)) {
            return false;
        }
        Optional<byte[]> key = properties.keyFor(parsed.get().version());
        if (key.isEmpty()) {
            return false;
        }
        byte[] expected = mac(key.get(), userId, kind, ownerId, icalToken).getBytes(StandardCharsets.UTF_8);
        byte[] presented = parsed.get().mac().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, presented);
    }

    private Optional<Parsed> parse(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != PARTS || properties.keyFor(parts[0]).isEmpty()) {
            return Optional.empty();
        }
        try {
            long id = Long.parseLong(parts[1]);
            if (!Long.toString(id).equals(parts[1])) {
                return Optional.empty();
            }
            return Optional.of(new Parsed(parts[0], id, parts[2]));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String mac(byte[] key, Long userId, OwnerType kind, Long ownerId, String icalToken) {
        try {
            Mac hmac = Mac.getInstance(HMAC_ALGORITHM);
            hmac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            String message = userId + "|" + kind.name() + "|" + ownerId + "|" + icalToken;
            byte[] digest = hmac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            // Deliberately drop the cause: it must not carry key material into logs.
            throw new IllegalStateException("HMAC computation failed");
        }
    }

    private record Parsed(String version, Long userId, String mac) {
        @Override
        public String toString() {
            return "Parsed[version=" + version + ", userId=" + userId + "]";
        }
    }
}
