package com.wilton.playground.user.config;

import static com.wilton.playground.common.test.TestConstants.principal;
import static com.wilton.playground.user.service.impl.TestPersonDisplayConfiguration.personDisplayWithKey;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.impl.TestPersonDisplayConfiguration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ContextConsumer;

class HiddenUserKeyStartupTest {

    private static final String PROPERTY = "playground.hidden-user.handle-hmac-key";
    private static final String FIXED_MESSAGE = "playground.hidden-user.handle-hmac-key must be at least 32 bytes";
    private static final String KEY_32 = "startup-test-only-hidden-user-key-0123456789";
    private static final Long VIEWER_ID = 1L;
    private static final Long GAME_ID = 500L;
    private static final Long ACCOUNT_ID = 20L;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(
                    HiddenUserConfiguration.class, TestPersonDisplayConfiguration.class, HiddenUsers.class);

    @Test
    void validKey_starts() {
        withKey(KEY_32).run(context -> {
            assertStarts(context);
            assertThat(handle(context.getBean(HiddenUsers.class)))
                    .isEqualTo(handle(new HiddenUsers(personDisplayWithKey(KEY_32))));
        });
    }

    @Test
    void missingKey_failsWithTheFixedMessage() {
        runner.run(failsWithTheFixedMessage(""));
    }

    @Test
    void emptyKey_failsWithTheFixedMessage() {
        withKey("").run(failsWithTheFixedMessage(""));
    }

    @Test
    void thirtyOneByteKey_fails_thirtyTwoByteKey_starts() {
        String asciiKey31 = KEY_32.substring(0, 31);
        String multiByteKey31 = "é".repeat(15) + "a";
        withKey(asciiKey31).run(failsWithTheFixedMessage(asciiKey31));
        withKey(multiByteKey31).run(failsWithTheFixedMessage(multiByteKey31));
        withKey(KEY_32.substring(0, 32)).run(HiddenUserKeyStartupTest::assertStarts);
        withKey("é".repeat(16)).run(HiddenUserKeyStartupTest::assertStarts);
    }

    @Test
    void shortKey_noBindExceptionInTheChain_noMessageContainsTheKey() {
        String shortKey = "startup-test-short-key";
        withKey(shortKey).run(context -> {
            assertThat(context.getStartupFailure() != null).as("startup failed").isTrue();
            for (Throwable t = context.getStartupFailure(); t != null; t = t.getCause()) {
                assertThat(t instanceof BindException)
                        .as("a BindException is in the startup failure chain")
                        .isFalse();
                assertThat(String.valueOf(t.getMessage()).contains(shortKey))
                        .as("a startup failure message contains the key")
                        .isFalse();
            }
        });
    }

    @Test
    void toString_omitsTheKey() {
        String text = new HiddenUserProperties(KEY_32).toString();

        assertThat(text.contains(KEY_32)).isFalse();
        assertThat(text).isEqualTo("HiddenUserProperties[handleHmacKey=<redacted>]");
    }

    private ApplicationContextRunner withKey(String key) {
        return runner.withPropertyValues(PROPERTY + "=" + key);
    }

    private static void assertStarts(AssertableApplicationContext context) {
        assertThat(context.getStartupFailure() == null)
                .as("the context started")
                .isTrue();
        assertThat(context).hasSingleBean(HiddenUsers.class);
    }

    private static ContextConsumer<AssertableApplicationContext> failsWithTheFixedMessage(String key) {
        return context -> {
            Throwable failure = context.getStartupFailure();
            assertThat(failure != null).as("startup failed").isTrue();
            Throwable root = failure;
            for (Throwable t = failure; t != null; t = t.getCause()) {
                assertThat(!key.isEmpty() && String.valueOf(t.getMessage()).contains(key))
                        .as("a startup failure message contains the key")
                        .isFalse();
                root = t;
            }
            assertThat(root instanceof IllegalStateException)
                    .as("the root cause is an IllegalStateException")
                    .isTrue();
            assertThat(FIXED_MESSAGE.equals(root.getMessage()))
                    .as("the root cause carries the fixed message")
                    .isTrue();
        };
    }

    private static String handle(HiddenUsers hiddenUsers) {
        UserGraphQLDto user = new UserGraphQLDto();
        user.setId(ACCOUNT_ID);
        BlockedUserContext context = new BlockedUserContext() {
            @Override
            public Set<Long> getBlockedUserIds() {
                return Set.of(ACCOUNT_ID);
            }

            @Override
            public boolean isBlocked(Long userId) {
                return ACCOUNT_ID.equals(userId);
            }
        };
        return ((HiddenUserGraphQLDto) hiddenUsers.onGame(user, GAME_ID, principal(VIEWER_ID), context)).id();
    }
}
