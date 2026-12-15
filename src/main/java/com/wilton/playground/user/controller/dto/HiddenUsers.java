package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.config.HiddenUserProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class HiddenUsers {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_KEY_BYTES = 32;
    private static final int HANDLE_BYTES = 16;

    private final SecretKeySpec key;

    @Autowired
    public HiddenUsers(HiddenUserProperties properties) {
        byte[] keyBytes =
                Objects.requireNonNullElse(properties.handleHmacKey(), "").getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("playground.hidden-user.handle-hmac-key must be at least 32 bytes");
        }
        this.key = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
    }

    public static boolean hides(Long userId, @Nullable BlockedUserContext context) {
        return BlockedUserContext.orEmpty(context).isBlocked(userId);
    }

    public static Set<Long> shown(Collection<Long> userIds, @Nullable BlockedUserContext context) {
        return userIds.stream()
                .filter(userId -> !hides(userId, context))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Object onGame(
            UserGraphQLDto user,
            Long gameId,
            @Nullable PlaygroundPrincipal viewer,
            @Nullable BlockedUserContext context) {
        return hides(user.getId(), context) ? hidden(user, gameId, viewer) : user;
    }

    public List<Object> playersOnGame(
            List<UserGraphQLDto> users,
            Long gameId,
            @Nullable PlaygroundPrincipal viewer,
            @Nullable BlockedUserContext context) {
        List<Object> players = new ArrayList<>(users.size());
        List<HiddenUserGraphQLDto> hiddenPlayers = new ArrayList<>();
        for (UserGraphQLDto user : users) {
            if (hides(user.getId(), context)) {
                hiddenPlayers.add(hidden(user, gameId, viewer));
            } else {
                players.add(user);
            }
        }
        players.addAll(hiddenPlayers);
        return players;
    }

    public Optional<Long> accountFor(
            @Nullable String hiddenUserId, Long gameId, Collection<Long> candidates, PlaygroundPrincipal viewer) {
        if (hiddenUserId == null) {
            return Optional.empty();
        }
        byte[] wanted = hiddenUserId.getBytes(StandardCharsets.US_ASCII);
        for (Long candidate : candidates) {
            if (!candidate.equals(viewer.id())
                    && MessageDigest.isEqual(
                            wanted, handle(viewer.id(), gameId, candidate).getBytes(StandardCharsets.US_ASCII))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    private HiddenUserGraphQLDto hidden(UserGraphQLDto user, Long gameId, @Nullable PlaygroundPrincipal viewer) {
        Objects.requireNonNull(gameId, "gameId");
        Objects.requireNonNull(viewer, "viewer");
        return new HiddenUserGraphQLDto(handle(viewer.id(), gameId, user.getId()));
    }

    private String handle(Long viewerId, Long gameId, Long userId) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(key);
            String message = "hidden-user|" + viewerId + "|" + gameId + "|" + userId;
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, HANDLE_BYTES));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC computation failed");
        }
    }
}
