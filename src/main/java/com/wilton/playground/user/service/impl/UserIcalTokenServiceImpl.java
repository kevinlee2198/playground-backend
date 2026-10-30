package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.repository.UserIcalTokenRepository;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserIcalTokenServiceImpl implements UserIcalTokenService {

    /** 256 bits; hex-encoded to 64 chars, the column width. */
    private static final int TOKEN_BYTES = 32;

    private final UserIcalTokenRepository userIcalTokenRepository;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public UserIcalTokenServiceImpl(UserIcalTokenRepository userIcalTokenRepository) {
        this(userIcalTokenRepository, Clock.systemUTC());
    }

    UserIcalTokenServiceImpl(UserIcalTokenRepository userIcalTokenRepository, Clock clock) {
        this.userIcalTokenRepository = userIcalTokenRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public String getOrCreateIcalToken(Long userId) {
        userIcalTokenRepository.insertIfAbsent(userId, generateToken());
        return userIcalTokenRepository
                .findTokenByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("No iCal token after insert for user " + userId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findIcalToken(Long userId) {
        return userIcalTokenRepository.findTokenByUserId(userId);
    }

    @Override
    @Transactional
    public Instant rotateIcalToken(Long userId) {
        // TIMESTAMPTZ stores microseconds; return what is stored.
        Instant rotatedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        userIcalTokenRepository.upsert(userId, generateToken(), rotatedAt);
        return rotatedAt;
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
