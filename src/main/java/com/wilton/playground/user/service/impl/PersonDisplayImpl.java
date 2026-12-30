package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.config.HiddenUserProperties;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.ShownPerson;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class PersonDisplayImpl implements PersonDisplay {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_KEY_BYTES = 32;
    private static final int HANDLE_BYTES = 16;
    private static final ShownPerson NOTHING = new ShownPerson(null, null);

    private final SecretKeySpec key;

    @Autowired
    PersonDisplayImpl(HiddenUserProperties properties) {
        byte[] keyBytes =
                Objects.requireNonNullElse(properties.handleHmacKey(), "").getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("playground.hidden-user.handle-hmac-key must be at least 32 bytes");
        }
        this.key = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
    }

    @Override
    public <T> Map<T, ShownPerson> inGame(
            Collection<T> athletes, Function<T, PersonToShow> person, BlockedUserContext viewersBlocks) {
        Map<T, ShownPerson> shown = new LinkedHashMap<>();
        Map<T, ShownPerson> notShown = new LinkedHashMap<>();
        for (T athlete : athletes) {
            ShownPerson answer = show(person.apply(athlete), viewersBlocks);
            (answer.equals(NOTHING) ? notShown : shown).put(athlete, answer);
        }
        shown.putAll(notShown);
        return shown;
    }

    @Override
    public ShownPerson toFellowMember(PersonToShow person, BlockedUserContext viewersBlocks) {
        return show(person, viewersBlocks);
    }

    @Override
    public ShownPerson toOutsider(PersonToShow person, boolean inPublicLeague, BlockedUserContext viewersBlocks) {
        return person.accountId() == null && !inPublicLeague ? NOTHING : show(person, viewersBlocks);
    }

    private static ShownPerson show(PersonToShow person, BlockedUserContext viewersBlocks) {
        if (person.accountId() == null) {
            return new ShownPerson(person.typedName(), null);
        }
        return PersonDisplay.hides(person.accountId(), viewersBlocks)
                ? NOTHING
                : new ShownPerson(person.accountName(), person.accountId());
    }

    @Override
    public String hiddenUserId(Long accountId, Long gameId, PlaygroundPrincipal viewer) {
        Objects.requireNonNull(gameId, "gameId");
        Objects.requireNonNull(viewer, "viewer");
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(key);
            String message = "hidden-user|" + viewer.id() + "|" + gameId + "|" + accountId;
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, HANDLE_BYTES));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC computation failed");
        }
    }
}
