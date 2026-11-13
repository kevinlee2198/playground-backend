package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class UserProfilePictureUploadGuardTest {

    private final UserProfilePictureUploadGuard guard = new UserProfilePictureUploadGuard();

    @Test
    void claimsOnlyProfilePictures() {
        assertThat(guard.purposes()).containsExactly(UploadPurpose.USER_PROFILE_PICTURE);
    }

    @Test
    void ownId_isAllowed() {
        UploadTargetDecision decision =
                guard.check(UploadPurpose.USER_PROFILE_PICTURE, 1L, TestConstants.principal(1L));

        assertThat(decision).isEqualTo(new UploadTargetDecision.Allowed());
    }

    @Test
    void otherId_isDenied_andLogged() {
        Logger logger = (Logger) LoggerFactory.getLogger(UserProfilePictureUploadGuard.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        UploadTargetDecision decision;
        try {
            decision = guard.check(UploadPurpose.USER_PROFILE_PICTURE, 2L, TestConstants.principal(1L));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(decision).isEqualTo(new UploadTargetDecision.Denied());
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .isEqualTo("authz_denied principalId=1 kind=user id=2 action=UPDATE outcome=DENIED");
    }
}
