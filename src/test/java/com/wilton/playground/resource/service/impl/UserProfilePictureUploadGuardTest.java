package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import org.junit.jupiter.api.Test;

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
    void otherId_isNotFound() {
        UploadTargetDecision decision =
                guard.check(UploadPurpose.USER_PROFILE_PICTURE, 2L, TestConstants.principal(1L));

        assertThat(decision).isEqualTo(new UploadTargetDecision.NotFound());
    }
}
