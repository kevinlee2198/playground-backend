package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.user.domain.SignInRemoval;
import com.wilton.playground.user.repository.SignInRemovalRepository;
import com.wilton.playground.user.service.SignInRemover;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class SignInRemoverImpl implements SignInRemover {

    private static final Logger log = LoggerFactory.getLogger(SignInRemoverImpl.class);

    private static final Duration LONGER_THAN_ANY_ACCESS_TOKEN = Duration.ofHours(1);

    private final SignInRemovalRepository signInRemovalRepository;
    private final SignInAccounts signInAccounts;
    private final Clock clock;

    @Autowired
    SignInRemoverImpl(SignInRemovalRepository signInRemovalRepository, SignInAccounts signInAccounts) {
        this(signInRemovalRepository, signInAccounts, Clock.systemUTC());
    }

    SignInRemoverImpl(SignInRemovalRepository signInRemovalRepository, SignInAccounts signInAccounts, Clock clock) {
        this.signInRemovalRepository = signInRemovalRepository;
        this.signInAccounts = signInAccounts;
        this.clock = clock;
    }

    @Override
    public void removeAll() {
        if (!signInAccounts.canBeRemoved()) {
            return;
        }
        List<RuntimeException> failures = new ArrayList<>();
        for (SignInRemoval removal : signInRemovalRepository.findAll()) {
            try {
                advance(removal);
            } catch (RuntimeException e) {
                failures.add(e);
            }
        }
        if (!failures.isEmpty()) {
            log.warn(
                    "{} account(s) could not be removed at the sign-in server, the next run tries again. The first failure:{}",
                    failures.size(),
                    FailureLog.traceOf(failures.getFirst()));
        }
    }

    private void advance(SignInRemoval removal) {
        Instant now = clock.instant();
        if (removal.getRemovedAt() == null) {
            signInAccounts.remove(removal.getKeycloakSub());
            removal.setRemovedAt(now);
            signInRemovalRepository.save(removal);
        } else if (!removal.getRemovedAt().plus(LONGER_THAN_ANY_ACCESS_TOKEN).isAfter(now)) {
            signInRemovalRepository.delete(removal);
        }
    }
}
