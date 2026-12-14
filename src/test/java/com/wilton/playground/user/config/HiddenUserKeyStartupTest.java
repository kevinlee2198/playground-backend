package com.wilton.playground.user.config;

import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class HiddenUserKeyStartupTest {

    private static final String PROPERTY = "playground.hidden-user.handle-hmac-key";
    private static final String FIXED_MESSAGE = "playground.hidden-user.handle-hmac-key must be at least 32 bytes";
    private static final String KEY_32 = "startup-test-only-hidden-user-key-0123456789";
    private static final Long VIEWER_ID = 1L;
    private static final Long GAME_ID = 500L;
    private static final Long ACCOUNT_ID = 20L;

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(HiddenUserConfiguration.class, HiddenUsers.class);

    @Test
    void validKey_starts() {
        runner.withPropertyValues(PROPERTY + "=" + KEY_32).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(HiddenUsers.class);
            assertThat(handle(context.getBean(HiddenUsers.class)))
                    .isEqualTo(handle(new HiddenUsers(new HiddenUserProperties(KEY_32))));
        });
    }

    @Test
    void missingKey_failsWithTheFixedMessage() {
        runner.run(HiddenUserKeyStartupTest::assertFailsWithTheFixedMessage);
    }

    @Test
    void emptyKey_failsWithTheFixedMessage() {
        runner.withPropertyValues(PROPERTY + "=").run(HiddenUserKeyStartupTest::assertFailsWithTheFixedMessage);
    }

    @Test
    void thirtyOneByteKey_fails_thirtyTwoByteKey_starts() {
        runner.withPropertyValues(PROPERTY + "=" + KEY_32.substring(0, 31))
                .run(HiddenUserKeyStartupTest::assertFailsWithTheFixedMessage);
        runner.withPropertyValues(PROPERTY + "=" + "é".repeat(15) + "a")
                .run(HiddenUserKeyStartupTest::assertFailsWithTheFixedMessage);
        runner.withPropertyValues(PROPERTY + "=" + KEY_32.substring(0, 32))
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(HiddenUsers.class));
        runner.withPropertyValues(PROPERTY + "=" + "é".repeat(16))
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(HiddenUsers.class));
    }

    @Test
    void shortKey_noBindExceptionInTheChain_noMessageContainsTheKey() {
        String shortKey = "startup-test-short-key";
        runner.withPropertyValues(PROPERTY + "=" + shortKey).run(context -> {
            assertThat(context).hasFailed();
            for (Throwable t = context.getStartupFailure(); t != null; t = t.getCause()) {
                assertThat(t).isNotInstanceOf(BindException.class);
                assertThat(String.valueOf(t.getMessage()).contains(shortKey)).isFalse();
            }
        });
    }

    @Test
    void toString_omitsTheKey() {
        String text = new HiddenUserProperties(KEY_32).toString();

        assertThat(text.contains(KEY_32)).isFalse();
        assertThat(text).isEqualTo("HiddenUserProperties[handleHmacKey=<redacted>]");
    }

    private static void assertFailsWithTheFixedMessage(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        assertThat(context.getStartupFailure())
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(FIXED_MESSAGE);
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
