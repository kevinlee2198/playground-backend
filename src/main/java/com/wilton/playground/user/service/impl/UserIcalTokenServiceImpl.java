package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.domain.UserIcalToken;
import com.wilton.playground.user.repository.UserIcalTokenRepository;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.security.SecureRandom;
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
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public UserIcalTokenServiceImpl(UserIcalTokenRepository userIcalTokenRepository) {
        this.userIcalTokenRepository = userIcalTokenRepository;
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
    public String rotateIcalToken(Long userId) {
        String token = generateToken();
        userIcalTokenRepository.upsert(userId, token);
        return token;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Long> findUserIdByIcalToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return userIcalTokenRepository.findByToken(token).map(UserIcalToken::getUserId);
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
